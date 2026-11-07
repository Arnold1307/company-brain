package dev.openbrain.proposals.adapter.out;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.openbrain.platform.GitWriteGate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The refusals in front of the only write path. They are checked through {@link GitWriteGate}, the same gate
 * {@code GitProcess.runWrite} runs first, because ArchitectureTest forbids any test but the Vault publisher to call runWrite.
 */
class GitVaultProposalPublisherWriteGateTest {

    private static final String URL = "https://gitlab.example.test/shop/vault.git";
    private static final String PROPOSAL_BRANCH = "HEAD:refs/heads/open-brain/mara/retouren-9c1";

    @Test
    void configWritesAreRefused() {
        assertThatThrownBy(() -> GitWriteGate.check(List.of("config", "--local", "user.name", "x"), Map.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> GitWriteGate.check(List.of("config", "remote.origin.pushurl", URL), Map.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void configHiddenBehindLeadingOptionsIsRefused() {
        assertThatThrownBy(() -> GitWriteGate.check(List.of("-c", "alias.x=push", "config", "--list"), Map.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"reset", "clean", "checkout", "branch", "tag", "gc", "update-ref", ""})
    void unknownWriteSubcommandsAreRefused(String subcommand) {
        assertThatThrownBy(() -> GitWriteGate.check(subcommand.isEmpty() ? List.of() : List.of(subcommand, "--hard"), Map.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void pushToMainOrAnyNonProposalBranchIsRefused() {
        assertThatThrownBy(() -> GitWriteGate.check(List.of("push", URL, "HEAD:refs/heads/main"), Map.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> GitWriteGate.check(List.of("push", URL, "HEAD:refs/heads/feature/x"), Map.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> GitWriteGate.check(List.of("push", URL, "HEAD:refs/heads/open-brain/../main"), Map.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void pushByRemoteNameOrWithUserInfoIsRefused() {
        assertThatThrownBy(() -> GitWriteGate.check(List.of("push", "origin", PROPOSAL_BRANCH), Map.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> GitWriteGate.check(List.of("push", "https://user:secret@gitlab.example.test/x.git", PROPOSAL_BRANCH), Map.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void pushWithUnknownMergeRequestOptionIsRefused() {
        assertThatThrownBy(() -> GitWriteGate.check(List.of("push", URL, PROPOSAL_BRANCH),
                Map.of("merge_request.approve", "true")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> GitWriteGate.check(List.of("push", URL, PROPOSAL_BRANCH),
                Map.of("merge_request.title", "line\nbreak")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void pushOptionsOnNonPushCommandsAreRefused() {
        assertThatThrownBy(() -> GitWriteGate.check(List.of("add", "--", "inbox/x.md"),
                Map.of("merge_request.create", "")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"inbox/*.md", "inbox/x?.md", "../secret.md", ":(glob)inbox/x.md", "inbox/a b\\c.md"})
    void addRefusesGlobsTraversalAndPathspecMagic(String path) {
        assertThatThrownBy(() -> GitWriteGate.check(List.of("add", "--", path), Map.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void worktreeRemoveWithoutForceIsRefused() {
        assertThatThrownBy(() -> GitWriteGate.check(List.of("worktree", "remove", "/tmp/wt"), Map.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void commitWithExtraArgumentsIsRefused() {
        assertThatThrownBy(() -> GitWriteGate.check(
                List.of("commit", "--amend", "--no-gpg-sign", "--author=Mara <mara@example.test>", "-m", "x"), Map.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void proposalWritesWithinTheirRulesAreAccepted() {
        assertThatCode(() -> GitWriteGate.check(List.of("push", URL, PROPOSAL_BRANCH),
                Map.of("merge_request.create", "", "merge_request.target", "main")))
                .doesNotThrowAnyException();
        assertThatCode(() -> GitWriteGate.check(List.of("add", "--", "inbox/Rückgabe Prozess.md"), Map.of()))
                .doesNotThrowAnyException();
        assertThatCode(() -> GitWriteGate.check(List.of("worktree", "remove", "--force", "/tmp/wt"), Map.of()))
                .doesNotThrowAnyException();
    }
}
