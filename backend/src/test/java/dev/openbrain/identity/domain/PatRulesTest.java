package dev.openbrain.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.Set;
import org.junit.jupiter.api.Test;

class PatRulesTest {

    private static final LocalDate TODAY = LocalDate.parse("2026-11-05");

    @Test
    void readingNeedsReadApiOrApi() {
        assertThat(PatRules.canRead(Set.of("read_api"))).isTrue();
        assertThat(PatRules.canRead(Set.of("api"))).isTrue();
        assertThat(PatRules.canRead(Set.of("read_user", "write_repository"))).isFalse();
        assertThat(PatRules.canRead(Set.of())).isFalse();
    }

    @Test
    void unknownScopesAreLeftToGitLab() {
        assertThat(PatRules.canRead(null)).isTrue();
        assertThat(PatRules.canPropose(null)).isTrue();
    }

    @Test
    void proposingNeedsWriteRepositoryOrApi() {
        assertThat(PatRules.canPropose(Set.of("read_api", "write_repository"))).isTrue();
        assertThat(PatRules.canPropose(Set.of("api"))).isTrue();
        assertThat(PatRules.canPropose(Set.of("read_api"))).isFalse();
        assertThat(PatRules.canPropose(Set.of("read_repository"))).isFalse();
    }

    @Test
    void tokenIsExpiredOnItsExpiryDate() {
        assertThat(PatRules.isExpired(LocalDate.parse("2026-11-06"), TODAY)).isFalse();
        assertThat(PatRules.isExpired(TODAY, TODAY)).isTrue();
        assertThat(PatRules.isExpired(LocalDate.parse("2026-11-04"), TODAY)).isTrue();
        assertThat(PatRules.isExpired(null, TODAY)).isFalse();
    }

    @Test
    void emailMatchIgnoresCaseAndSpaces() {
        assertThat(PatRules.emailMatches("mara@firma.de", " MARA@Firma.de ")).isTrue();
        assertThat(PatRules.emailMatches("mara@firma.de", "fremd@firma.de")).isFalse();
    }

    @Test
    void missingEmailDoesNotMatch() {
        assertThat(PatRules.emailMatches("mara@firma.de", null)).isFalse();
        assertThat(PatRules.emailMatches("mara@firma.de", "")).isFalse();
        assertThat(PatRules.emailMatches("mara@firma.de", "  ")).isFalse();
    }

    @Test
    void assignedUsernameMatchesCaseInsensitively() {
        assertThat(PatRules.usernameMatches("mweber", "mweber")).isTrue();
        assertThat(PatRules.usernameMatches("MWeber", "mweber")).isTrue();
        assertThat(PatRules.usernameMatches("mweber", "jemand")).isFalse();
        assertThat(PatRules.usernameMatches(null, "mweber")).isFalse();
        assertThat(PatRules.usernameMatches("mweber", null)).isFalse();
    }

    @Test
    void onlyTheFullApiScopeIsBroad() {
        assertThat(PatRules.isBroad(Set.of("api"))).isTrue();
        assertThat(PatRules.isBroad(Set.of("read_api", "api"))).isTrue();
        assertThat(PatRules.isBroad(Set.of("read_api", "write_repository"))).isFalse();
        assertThat(PatRules.isBroad(null)).isFalse();
    }

    @Test
    void wellFormedTokenIsVisibleAsciiOfBoundedLength() {
        assertThat(PatRules.isWellFormed("glpat-abc_DEF-123")).isTrue();
        assertThat(PatRules.isWellFormed("x")).isTrue();
        assertThat(PatRules.isWellFormed("a".repeat(PatRules.MAX_LENGTH))).isTrue();
        assertThat(PatRules.isWellFormed("a".repeat(PatRules.MAX_LENGTH + 1))).isFalse();
        assertThat(PatRules.isWellFormed("")).isFalse();
        assertThat(PatRules.isWellFormed("glpat x")).isFalse();
        assertThat(PatRules.isWellFormed("glpat\r\nX-Evil: 1")).isFalse();
        assertThat(PatRules.isWellFormed("glpat-ä")).isFalse();
        assertThat(PatRules.isWellFormed("~!")).isTrue();
        assertThat(PatRules.isWellFormed("a\u007f")).isFalse();
    }

    @Test
    void usernameRuleFollowsGitLab() {
        assertThat(PatRules.isValidUsername("mweber")).isTrue();
        assertThat(PatRules.isValidUsername("m.weber_2-x")).isTrue();
        assertThat(PatRules.isValidUsername("no spaces")).isFalse();
        assertThat(PatRules.isValidUsername("")).isFalse();
        assertThat(PatRules.isValidUsername("a".repeat(256))).isFalse();
        assertThat(PatRules.isValidUsername("a".repeat(255))).isTrue();
    }
}
