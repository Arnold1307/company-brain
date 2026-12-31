package dev.openbrain.assistant;

import static dev.openbrain.identity.AccessScopeTestSupport.scopeOf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;

import dev.openbrain.PostgresTestBase;
import dev.openbrain.assistant.application.ChatId;
import dev.openbrain.assistant.application.ModelAnswer;
import dev.openbrain.assistant.application.port.ChatRepository;
import dev.openbrain.catalog.CommitSha;
import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.identity.AccessScopeResolver;
import dev.openbrain.identity.Role;
import dev.openbrain.identity.UserId;
import dev.openbrain.identity.application.GitLabConnectionView;
import dev.openbrain.identity.application.InviteUser;
import dev.openbrain.identity.application.ShowGitLabConnection;
import dev.openbrain.identity.application.port.PasswordHasher;
import dev.openbrain.identity.domain.PasswordPolicy;
import dev.openbrain.knowledge.DocumentInput;
import dev.openbrain.knowledge.DocumentType;
import dev.openbrain.knowledge.KnowledgeWriter;
import dev.openbrain.knowledge.SectionInput;
import dev.openbrain.knowledge.SnapshotId;
import dev.openbrain.testsupport.FakeAi;
import jakarta.servlet.http.Cookie;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** The chat endpoints through the real Spring Security chain and a real session; the AI is the deterministic fake. */
@AutoConfigureMockMvc
@Import(ChatHttpIT.Config.class)
class ChatHttpIT extends PostgresTestBase {
    private static final String EMAIL = "chat@firma.de";
    private static final String PW = "Märchenwald#7!";
    private static final AtomicInteger NEXT_IP = new AtomicInteger(1);
    private static final Pattern EVENT_NAME = Pattern.compile("(?m)^event:(\\S+)");

    @TestConfiguration
    static class Config {
        @Bean @Primary FakeAi fakeAi() { return new FakeAi(); }
    }

    @MockitoBean AccessScopeResolver scopes;
    @MockitoBean ShowGitLabConnection connection;
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired InviteUser inviteUser;
    @Autowired PasswordHasher passwordHasher;
    @Autowired KnowledgeWriter writer;
    @Autowired ChatRepository chats;
    @Autowired FakeAi ai;

    private final Map<String, Cookie> cookies = new LinkedHashMap<>();
    private String ip = "";
    private SourceId shop;
    private long chat;

    @BeforeEach void setUp() throws Exception {
        jdbc.update("delete from chat");
        jdbc.update("delete from source_snapshot");
        jdbc.update("delete from spring_session");
        jdbc.update("delete from auth_event");
        jdbc.update("delete from user_token");
        jdbc.update("delete from app_user");
        shop = new SourceId(Objects.requireNonNull(
                jdbc.queryForObject("select id from source where gitlab_path = 'shop/backend'", Long.class)));
        SnapshotId live = writer.beginSnapshot(shop, RefKind.LIVE, new CommitSha(String.format("%040x", 1)));
        writer.addDocument(live, new DocumentInput("fachlich/Retouren.md", DocumentType.DOC, "Test", Map.of(), List.of(),
                List.of(), List.of(new SectionInput(List.of("Frist"), "frist", "Retourenfrist beträgt 14 Tage", "hash-frist")),
                new CommitSha(String.format("%040x", 1)), Instant.parse("2026-08-01T10:00:00Z"), "Test"));
        writer.activate(live);

        when(scopes.resolve(any())).thenReturn(scopeOf(shop));
        when(connection.show(any())).thenReturn(new GitLabConnectionView(
                GitLabConnectionView.State.CONNECTED, "mara", "Mara", List.of("read_api"), null, true, false, null));
        ai.recover();
        ai.respond(new ModelAnswer("Die Frist beträgt 14 Tage [S1].", List.of("S1")));
        cookies.clear();
        ip = "10.30." + (NEXT_IP.get() / 250) + "." + (NEXT_IP.getAndIncrement() % 250 + 1);
        signIn();
        MvcResult created = call(post("/api/chats").contentType(MediaType.APPLICATION_JSON), true);
        chat = Long.parseLong(created.getResponse().getContentAsString().replaceAll("\\D", ""));
    }

    @Test void chatOfAnotherUserIsNotFoundOverHttp() throws Exception {
        Long otherId = jdbc.queryForObject("""
                insert into app_user(email, name, role, status, created_at, updated_at)
                values ('other@firma.de', 'Other', 'USER', 'ACTIVE', now(), now()) returning id
                """, Long.class);
        ChatId foreign = chats.create(new UserId(Objects.requireNonNull(otherId)));

        assertThat(call(get("/api/chats/" + foreign.value()), true).getResponse().getStatus()).isEqualTo(404);
        assertThat(call(post("/api/chats/" + foreign.value() + "/messages").contentType(MediaType.APPLICATION_JSON)
                .content(message("Retourenfrist")), true).getResponse().getStatus()).isEqualTo(404);
        assertThat(ai.structuredCalls()).isZero();
    }

    @Test void streamEmitsStepThenDeltasThenCitationThenDone() throws Exception {
        List<String> events = eventNames(stream("Retourenfrist"));

        assertThat(events.getFirst()).isEqualTo("step");
        assertThat(events.getLast()).isEqualTo("done");
        assertThat(events).doesNotContain("error");
        int firstDelta = events.indexOf("delta");
        int lastDelta = events.lastIndexOf("delta");
        assertThat(firstDelta).isGreaterThan(0);
        assertThat(events.indexOf("citation")).isGreaterThan(lastDelta);
        assertThat(events.indexOf("citation")).isLessThan(events.indexOf("done"));
    }

    @Test void aiOutageEndsTheStreamWithAnErrorEvent() throws Exception {
        ai.fail();
        String body = stream("Retourenfrist");

        List<String> events = eventNames(body);
        assertThat(events.getFirst()).isEqualTo("step");
        assertThat(events.getLast()).isEqualTo("error");
        assertThat(body).contains("KI nicht erreichbar");
    }

    @Test void messageWithoutCsrfTokenIsRejectedBeforeAnyModelCall() {
        int before = ai.structuredCalls();
        MvcResult result = call(post("/api/chats/" + chat + "/messages").contentType(MediaType.APPLICATION_JSON)
                .content(message("Retourenfrist")), false);

        assertThat(result.getResponse().getStatus()).isEqualTo(403);
        assertThat(ai.structuredCalls()).isEqualTo(before);
    }

    private String stream(String question) throws Exception {
        MvcResult started = call(post("/api/chats/" + chat + "/messages").contentType(MediaType.APPLICATION_JSON)
                .content(message(question)), true);
        assertThat(started.getRequest().isAsyncStarted() || started.getResponse().getStatus() == 202).isTrue();
        MvcResult finished = mvc.perform(asyncDispatch(started))
                .andReturn();
        return finished.getResponse().getContentAsString();
    }

    private static List<String> eventNames(String body) {
        List<String> names = new java.util.ArrayList<>();
        Matcher matcher = EVENT_NAME.matcher(body);
        while (matcher.find()) names.add(matcher.group(1));
        return names;
    }

    private static String message(String text) {
        return "{\"text\":\"" + text + "\",\"mode\":\"FRAGE\",\"sources\":[" + "],\"page\":null}";
    }

    private MvcResult call(MockHttpServletRequestBuilder request, boolean withCsrf) {
        request.with(r -> {
            r.setRemoteAddr(ip);
            return r;
        });
        if (!cookies.isEmpty()) {
            request.cookie(cookies.values().toArray(Cookie[]::new));
        }
        Cookie csrf = cookies.get("XSRF-TOKEN");
        if (withCsrf && csrf != null) {
            request.header("X-XSRF-TOKEN", csrf.getValue());
        }
        try {
            MvcResult result = mvc.perform(request).andReturn();
            for (Cookie c : result.getResponse().getCookies()) {
                if (c.getMaxAge() == 0 || c.getValue().isEmpty()) {
                    cookies.remove(c.getName());
                } else {
                    cookies.put(c.getName(), c);
                }
            }
            return result;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private void signIn() {
        var invitation = inviteUser.invite(null, EMAIL, "Mara", Role.USER);
        jdbc.update("update app_user set password_hash = ?, status = 'ACTIVE' where id = ?",
                passwordHasher.hash(PasswordPolicy.normalize(PW)), invitation.user().id().value());
        call(get("/api/session"), false);
        MvcResult res = call(post("/api/session").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + EMAIL + "\",\"password\":\"" + PW + "\"}"), true);
        assertThat(res.getResponse().getStatus()).isEqualTo(200);
    }
}
