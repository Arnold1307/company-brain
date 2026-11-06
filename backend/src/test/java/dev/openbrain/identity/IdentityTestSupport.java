package dev.openbrain.identity;

import com.jayway.jsonpath.JsonPath;
import dev.openbrain.identity.application.port.PasswordHasher;
import jakarta.servlet.http.Cookie;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** Test clock, a counter around the real password hasher and a small cookie-keeping browser for the identity ITs. */
final class IdentityTestSupport {

    static final String PW = "Märchenwald#7!";

    private static final AtomicInteger NEXT_IP = new AtomicInteger(1);

    private IdentityTestSupport() {}

    @TestConfiguration(proxyBeanMethods = false)
    static class Config {

        @Bean
        @Primary
        MutableClock testClock() {
            return new MutableClock(Instant.parse("2026-11-05T08:00:00Z"));
        }

        @Bean
        HashCounter hashCounter() {
            return new HashCounter();
        }

        /** Wraps the real Argon2 hasher: every call still hashes, the counter only observes. */
        @Bean
        static BeanPostProcessor countHashes(org.springframework.beans.factory.ObjectProvider<HashCounter> counter) {
            return new BeanPostProcessor() {
                @Override
                public Object postProcessAfterInitialization(Object bean, String beanName) {
                    if (bean instanceof PasswordHasher real && !(bean instanceof CountingHasher)) {
                        return new CountingHasher(real, counter.getObject());
                    }
                    return bean;
                }
            };
        }
    }

    /** A clock the test moves forward. Never moves backwards, so per-IP windows stay consistent across tests. */
    static final class MutableClock extends Clock {
        private final AtomicReference<Instant> now;

        MutableClock(Instant start) {
            this.now = new AtomicReference<>(start);
        }

        void plusMinutes(long minutes) {
            now.updateAndGet(i -> i.plus(Duration.ofMinutes(minutes)));
        }

        void plusHours(long hours) {
            now.updateAndGet(i -> i.plus(Duration.ofHours(hours)));
        }

        void plusDays(long days) {
            now.updateAndGet(i -> i.plus(Duration.ofDays(days)));
        }

        /**
         * Sets the time. Only for a test context of its own (ConnectGitLabIT): its tests need fixed dates, and each
         * test signs in from a fresh address, so the per-address windows do not see the jump.
         */
        void set(Instant instant) {
            now.set(instant);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now.get();
        }
    }

    static final class HashCounter {
        private final AtomicInteger calls = new AtomicInteger();

        int calls() {
            return calls.get();
        }

        void reset() {
            calls.set(0);
        }
    }

    record CountingHasher(PasswordHasher real, HashCounter counter) implements PasswordHasher {
        @Override
        public String hash(String password) {
            counter.calls.incrementAndGet();
            return real.hash(password);
        }

        @Override
        public boolean matches(String password, String hash) {
            counter.calls.incrementAndGet();
            return real.matches(password, hash);
        }
    }

    record Res(int status, String body, Map<String, Cookie> cookies) {
        Cookie cookie(String name) {
            Cookie cookie = cookies.get(name);
            if (cookie == null) {
                throw new AssertionError("no cookie " + name + " in response, got " + cookies.keySet());
            }
            return cookie;
        }

        @Nullable Object json(String field) {
            return JsonPath.read(body, "$." + field);
        }

        String text(String field) {
            Object value = json(field);
            if (!(value instanceof String s)) {
                throw new AssertionError("no text field " + field + " in " + body);
            }
            return s;
        }
    }

    /**
     * One browser: keeps cookies (session and CSRF token) between requests, sends the CSRF header on writes unless
     * told not to, and comes from its own IP address so per-IP limits of different tests do not interfere.
     */
    static final class Browser {
        private final MockMvc mvc;
        private final Map<String, Cookie> cookies = new LinkedHashMap<>();
        private final String ip;
        private @Nullable String forwardedFor;

        Browser(MockMvc mvc) {
            this(mvc, "10.0." + (NEXT_IP.get() / 250) + "." + (NEXT_IP.getAndIncrement() % 250 + 1));
        }

        Browser(MockMvc mvc, String ip) {
            this.mvc = mvc;
            this.ip = ip;
        }

        String ip() {
            return ip;
        }

        /** Sends an X-Forwarded-For header, as a client behind (or pretending to be behind) a proxy would. */
        Browser forwardedFor(String address) {
            this.forwardedFor = address;
            return this;
        }

        Res get(String path) {
            return send(HttpMethod.GET, path, null, true);
        }

        Res post(String path, String json) {
            return send(HttpMethod.POST, path, json, true);
        }

        Res put(String path, String json) {
            return send(HttpMethod.PUT, path, json, true);
        }

        Res patch(String path, String json) {
            return send(HttpMethod.PATCH, path, json, true);
        }

        Res delete(String path) {
            return send(HttpMethod.DELETE, path, null, true);
        }

        Res sendWithoutCsrf(HttpMethod method, String path, String json) {
            return send(method, path, json, false);
        }

        Res signIn(String email, String password) {
            return post("/api/session", "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}");
        }

        @Nullable String sessionCookie() {
            Cookie c = cookies.get("SESSION");
            return c == null ? null : c.getValue();
        }

        private Res send(HttpMethod method, String path, @Nullable String json, boolean withCsrf) {
            boolean unsafe = !(method == HttpMethod.GET || method == HttpMethod.HEAD);
            if (unsafe && withCsrf && !cookies.containsKey("XSRF-TOKEN")) {
                send(HttpMethod.GET, "/api/session", null, false);
            }
            MockHttpServletRequestBuilder request = MockMvcRequestBuilders.request(method, path)
                    .header("X-Correlation-Id", "test-correlation-id")
                    .with(r -> {
                        r.setRemoteAddr(ip);
                        return r;
                    });
            if (forwardedFor != null) {
                request.header("X-Forwarded-For", forwardedFor);
            }
            if (!cookies.isEmpty()) {
                request.cookie(cookies.values().toArray(Cookie[]::new));
            }
            if (json != null) {
                request.contentType(MediaType.APPLICATION_JSON).content(json);
            }
            Cookie csrf = cookies.get("XSRF-TOKEN");
            if (unsafe && withCsrf && csrf != null) {
                request.header("X-XSRF-TOKEN", csrf.getValue());
            }
            try {
                MockHttpServletResponse response = mvc.perform(request).andReturn().getResponse();
                Map<String, Cookie> received = new LinkedHashMap<>();
                for (Cookie c : response.getCookies()) {
                    received.put(c.getName(), c);
                    if (c.getMaxAge() == 0 || c.getValue().isEmpty()) {
                        cookies.remove(c.getName());
                    } else {
                        cookies.put(c.getName(), c);
                    }
                }
                return new Res(response.getStatus(), response.getContentAsString(), received);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }
    }
}
