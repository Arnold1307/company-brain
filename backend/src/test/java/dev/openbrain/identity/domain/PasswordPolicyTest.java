package dev.openbrain.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class PasswordPolicyTest {

    private final PasswordPolicy policy = PasswordPolicy.withBundledList();

    private PasswordPolicy.Result check(String password) {
        return policy.check(password);
    }

    @Test
    void shortPasswordIsRejected() {
        assertThat(check("kurz12345").ok()).isFalse();
        assertThat(check("kurz12345").problem()).isEqualTo(PasswordPolicy.Problem.TOO_SHORT);
    }

    @Test
    void commonPasswordIsRejected() {
        assertThat(check("passwort12345").ok()).isFalse();
        assertThat(check("passwort12345").problem()).isEqualTo(PasswordPolicy.Problem.TOO_COMMON);
    }

    @Test
    void commonPasswordIsRejectedRegardlessOfCaseAndDecoration() {
        assertThat(check("Password123456!").ok()).isFalse();
        assertThat(check("!!Qwertzuiop2024").ok()).isFalse();
    }

    @Test
    void twelveCharsWithUmlautsAreAccepted() {
        assertThat(check("Märchenwald#7!").ok()).isTrue();
    }

    @Test
    void lengthCountsCharactersNotBytesOrDecomposedMarks() {
        // 10 visible characters, umlauts written decomposed (a + combining diaeresis, 12 code units): too short.
        assertThat(check("märchenwäl").ok()).isFalse();
        // exactly 12 characters
        assertThat(check("Zitronenbaum").ok()).isTrue();
    }

    @Test
    void absurdlyLongPasswordIsRejected() {
        assertThat(check("x".repeat(PasswordPolicy.MAX_LENGTH + 1)).problem()).isEqualTo(PasswordPolicy.Problem.TOO_LONG);
    }

    @Test
    void normalizationMakesComposedAndDecomposedInputEqual() {
        assertThat(PasswordPolicy.normalize("Märchen")).isEqualTo(PasswordPolicy.normalize("Märchen"));
    }
}
