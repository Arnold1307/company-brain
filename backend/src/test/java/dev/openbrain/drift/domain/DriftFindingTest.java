package dev.openbrain.drift.domain;

import static dev.openbrain.drift.domain.FindingStatus.AKZEPTIERT;
import static dev.openbrain.drift.domain.FindingStatus.BEHOBEN;
import static dev.openbrain.drift.domain.FindingStatus.IN_BEARBEITUNG;
import static dev.openbrain.drift.domain.FindingStatus.OFFEN;
import static dev.openbrain.drift.domain.FindingType.DOKU_NICHT_GEPFLEGT;
import static dev.openbrain.drift.domain.FindingType.WIDERSPRUCH;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.openbrain.catalog.SourceId;
import dev.openbrain.identity.UserId;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class DriftFindingTest {

    private static final UserId USER = new UserId(1);

    @Test
    void acceptRequiresReason() {
        assertThatThrownBy(() -> finding().accept(USER, " "))
                .isInstanceOf(DriftFinding.ReasonRequired.class);
    }

    @Test
    void statusChangeIsLogged() {
        DriftFinding finding = finding();

        finding.startWork(USER);

        assertThat(finding.status()).isEqualTo(IN_BEARBEITUNG);
        assertThat(finding.history()).extracting(FindingStatusChange::to).containsExactly(IN_BEARBEITUNG);
    }

    @Test
    void systemResolvesWhenNoLongerFound() {
        DriftFinding finding = finding();

        finding.notFoundAnymore();

        assertThat(finding.status()).isEqualTo(BEHOBEN);
    }

    @Test
    void resolvedReopensWhenFoundAgain() {
        DriftFinding finding = finding();
        finding.notFoundAnymore();

        finding.seenAgain();

        assertThat(finding.status()).isEqualTo(OFFEN);
    }

    @Test
    void acceptedStaysAcceptedWhenSeenAgain() {
        DriftFinding finding = finding();
        finding.accept(USER, "bewusst zurückgestellt");

        finding.seenAgain();

        assertThat(finding.status()).isEqualTo(AKZEPTIERT);
    }

    @Test
    void fingerprintIgnoresCaseAndWhitespace() {
        Fingerprint first = Fingerprint.of(WIDERSPRUCH, Set.of(new SourceId(2), new SourceId(1)), List.of("A  b"));
        Fingerprint second = Fingerprint.of(WIDERSPRUCH, Set.of(new SourceId(1), new SourceId(2)), List.of("a b"));

        assertThat(first).isEqualTo(second);
    }

    @Test
    void cannotTransitionFromAccepted() {
        DriftFinding finding = finding();
        finding.accept(USER, "bewusst zurueckgestellt");

        assertThatThrownBy(() -> finding.startWork(USER))
                .isInstanceOf(DriftFinding.InvalidTransition.class);
        assertThatThrownBy(() -> finding.resolve(USER, "erledigt"))
                .isInstanceOf(DriftFinding.InvalidTransition.class);
        assertThatThrownBy(() -> finding.reopen(USER))
                .isInstanceOf(DriftFinding.InvalidTransition.class);
        assertThat(finding.status()).isEqualTo(AKZEPTIERT);
    }

    @Test
    void userResolvesAndReopens() {
        DriftFinding finding = finding();
        finding.resolve(USER, "manuell behoben");

        assertThat(finding.status()).isEqualTo(BEHOBEN);
        assertThat(finding.history()).extracting(FindingStatusChange::to).containsExactly(BEHOBEN);

        finding.reopen(USER);
        assertThat(finding.status()).isEqualTo(OFFEN);
        assertThat(finding.history()).extracting(FindingStatusChange::to).containsExactly(BEHOBEN, OFFEN);
    }

    @Test
    void sameStatusTransitionIsNoOp() {
        DriftFinding finding = finding();
        finding.changeStatus(OFFEN, USER, null);

        assertThat(finding.status()).isEqualTo(OFFEN);
        assertThat(finding.history()).isEmpty();
    }

    @Test
    void docGapFingerprintWithCommitShaMatchesString() {
        dev.openbrain.catalog.CommitSha sha = new dev.openbrain.catalog.CommitSha("0123456789abcdef0123456789abcdef01234567");
        Fingerprint fromSha = Fingerprint.ofDocGap(new SourceId(1), sha);
        Fingerprint fromString = Fingerprint.ofDocGap(new SourceId(1), "0123456789abcdef0123456789abcdef01234567");

        assertThat(fromSha).isEqualTo(fromString);
    }

    @Test
    void docGapFingerprintChangesWithLiveCommit() {
        Fingerprint first = Fingerprint.ofDocGap(new SourceId(1), "commit-1");
        Fingerprint second = Fingerprint.ofDocGap(new SourceId(1), "commit-2");

        assertThat(first).isNotEqualTo(second);
    }

    @Test
    void evidenceMustBelongToFindingSourceSet() {
        assertThatThrownBy(() -> new dev.openbrain.drift.application.NewFinding(
                        WIDERSPRUCH,
                        Set.of(new SourceId(1)),
                        new Fingerprint("fingerprint"),
                        dev.openbrain.drift.domain.FindingOrigin.NEU,
                        "title",
                        "text",
                        List.of(new Quote(new SourceId(2), "README.md", dev.openbrain.catalog.RefKind.LIVE, "0123456789abcdef0123456789abcdef01234567", "quote")),
                        null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Evidence source");
    }

    @Test
    void changeStatusFollowsTheRequestedTarget() {
        DriftFinding finding = finding();

        finding.changeStatus(IN_BEARBEITUNG, USER, null);
        finding.changeStatus(BEHOBEN, USER, " erledigt ");
        finding.changeStatus(OFFEN, USER, null);
        finding.changeStatus(AKZEPTIERT, USER, " bewusst ");

        assertThat(finding.history()).extracting(FindingStatusChange::to)
                .containsExactly(IN_BEARBEITUNG, BEHOBEN, OFFEN, AKZEPTIERT);
        assertThat(finding.history()).extracting(FindingStatusChange::reason)
                .containsExactly(null, "erledigt", null, "bewusst");
        assertThat(finding.status()).isEqualTo(AKZEPTIERT);
    }

    @Test
    void keepsWhatItWasOpenedWith() {
        Quote quote = new Quote(new SourceId(1), "README.md", dev.openbrain.catalog.RefKind.LIVE,
                "0123456789abcdef0123456789abcdef01234567", "quote");
        DriftFinding finding = DriftFinding.open(
                WIDERSPRUCH, Set.of(new SourceId(1)), "fingerprint", "NEU", "NOT_LIVE", "Befundtext", List.of(quote));

        assertThat(finding.type()).isEqualTo(WIDERSPRUCH);
        assertThat(finding.sources()).containsExactly(new SourceId(1));
        assertThat(finding.fingerprint()).isEqualTo("fingerprint");
        assertThat(finding.origin()).isEqualTo("NEU");
        assertThat(finding.stage()).isEqualTo("NOT_LIVE");
        assertThat(finding.text()).isEqualTo("Befundtext");
        assertThat(finding.evidence()).containsExactly(quote);
    }

    private static DriftFinding finding() {
        return DriftFinding.open(
                WIDERSPRUCH,
                Set.of(new SourceId(1)),
                "fingerprint",
                "NEU",
                "NOT_LIVE",
                "Befundtext",
                List.of());
    }
}
