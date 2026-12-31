package dev.openbrain.setup;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class SetupCodeTest {

    @Test
    void generatedCodeUsesUnambiguousAlphabetAndEightCharacters() {
        SetupCode setupCode = new SetupCode();
        String code = setupCode.current();
        assertThat(code).hasSize(8).matches("[A-HJ-NP-Z2-9]{8}");
        assertThat(setupCode.formatted()).hasSize(9).matches("[A-HJ-NP-Z2-9]{4}-[A-HJ-NP-Z2-9]{4}");
    }

    @Test
    void matchesCodeCaseInsensitivelyAndWithHyphen() {
        SetupCode setupCode = new SetupCode();
        String formatted = setupCode.formatted().toLowerCase();
        assertThat(setupCode.matches(formatted, "127.0.0.1")).isTrue();
    }

    @Test
    void codeLockoutAfterTenFailuresPerIp() {
        AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-11-15T10:00:00Z"));
        Clock clock = new Clock() {
            @Override
            public ZoneOffset getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(java.time.ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return now.get();
            }
        };
        SetupCode setupCode = new SetupCode(clock);
        String valid = setupCode.current();

        for (int i = 0; i < 10; i++) {
            assertThat(setupCode.check("WRONGCOD", "10.0.0.1")).isEqualTo(SetupCode.CheckResult.INVALID);
        }
        assertThat(setupCode.check(valid, "10.0.0.1")).isEqualTo(SetupCode.CheckResult.LOCKED_OUT);
        assertThat(setupCode.matches(valid, "10.0.0.1")).isFalse();

        // Another IP is not locked out
        assertThat(setupCode.check(valid, "10.0.0.2")).isEqualTo(SetupCode.CheckResult.MATCHED);

        // After 15 minutes + 1s, lockout expires
        now.set(now.get().plus(Duration.ofMinutes(15).plusSeconds(1)));
        assertThat(setupCode.check(valid, "10.0.0.1")).isEqualTo(SetupCode.CheckResult.MATCHED);
    }

    @Test
    void invalidateRejectsSubsequentChecks() {
        SetupCode setupCode = new SetupCode();
        String valid = setupCode.current();
        setupCode.invalidate();
        assertThat(setupCode.current()).isEmpty();
        assertThat(setupCode.matches(valid, "127.0.0.1")).isFalse();
    }
}
