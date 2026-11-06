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
        assertThat(PatRules.belongsTo("mara@firma.de", null, " MARA@Firma.de ", "mara")).isTrue();
        assertThat(PatRules.belongsTo("mara@firma.de", null, "fremd@firma.de", "mara")).isFalse();
    }

    @Test
    void missingEmailDoesNotMatch() {
        assertThat(PatRules.belongsTo("mara@firma.de", null, null, "mara")).isFalse();
        assertThat(PatRules.belongsTo("mara@firma.de", null, "", "mara")).isFalse();
    }

    @Test
    void assignedUsernameMatchesWhateverTheEmail() {
        assertThat(PatRules.belongsTo("mara@firma.de", "mweber", "anders@firma.de", "mweber")).isTrue();
        assertThat(PatRules.belongsTo("mara@firma.de", "MWeber", null, "mweber")).isTrue();
        assertThat(PatRules.belongsTo("mara@firma.de", "mweber", "anders@firma.de", "jemand")).isFalse();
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
