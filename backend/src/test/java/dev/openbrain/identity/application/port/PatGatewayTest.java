package dev.openbrain.identity.application.port;

import static org.assertj.core.api.Assertions.assertThat;

import dev.openbrain.identity.application.port.PatGateway.Failure;
import dev.openbrain.identity.application.port.PatGateway.GitLabAccount;
import dev.openbrain.identity.application.port.PatGateway.GitLabCallFailed;
import dev.openbrain.identity.application.port.PatGateway.GitLabProject;
import dev.openbrain.identity.application.port.PatGateway.ProjectPage;
import dev.openbrain.identity.application.port.PatGateway.TokenInfo;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Sichert die Default-Methoden des PAT-Ports und die Kopie-Verträge der Ergebnis-Records ab. */
class PatGatewayTest {

    /** Antwortet mit festen Werten und merkt sich, mit welchem PAT gefragt wurde. */
    private static final class FakeGateway implements PatGateway {
        final List<String> askedPats = new ArrayList<>();
        final GitLabAccount account = new GitLabAccount(7L, "anna", "Anna Test", null);
        final TokenInfo tokenInfo = new TokenInfo(LocalDate.of(2099, 1, 1), Set.of("read_api"), true);

        @Override
        public GitLabAccount account(String pat) {
            askedPats.add(pat);
            return account;
        }

        @Override
        public Optional<TokenInfo> tokenInfo(String pat) {
            askedPats.add(pat);
            return Optional.of(tokenInfo);
        }

        @Override
        public boolean canReadRepository(String pat, String projectPath) {
            return true;
        }
    }

    @Test
    void accountMitBasisUrlDelegiertAnDenPatAufruf() {
        FakeGateway gateway = new FakeGateway();

        GitLabAccount result = gateway.account("https://gitlab.example.de", "pat-123");

        assertThat(result).isSameAs(gateway.account);
        assertThat(gateway.askedPats).containsExactly("pat-123");
    }

    @Test
    void tokenInfoMitBasisUrlDelegiertAnDenPatAufruf() {
        FakeGateway gateway = new FakeGateway();

        Optional<TokenInfo> result = gateway.tokenInfo("https://gitlab.example.de", "pat-456");

        assertThat(result).containsSame(gateway.tokenInfo);
        assertThat(gateway.askedPats).containsExactly("pat-456");
    }

    @Test
    void projectsOhneUeberschreibungLiefertEineLeereSeite() {
        ProjectPage page = new FakeGateway().projects("https://gitlab.example.de", "pat", "app", 2);

        assertThat(page.items()).isEmpty();
        assertThat(page.hasMore()).isFalse();
    }

    @Test
    void tokenInfoKopiertDieScopesUndSchuetztVorNachtraeglichenAenderungen() {
        Set<String> scopes = new HashSet<>(Set.of("read_api"));

        TokenInfo info = new TokenInfo(null, scopes, true);
        scopes.add("write_repository");

        assertThat(info.scopes()).containsExactly("read_api");
        assertThat(info.expiresAt()).isNull();
        assertThat(info.active()).isTrue();
    }

    @Test
    void gitLabProjectKopiertDieBranches() {
        List<String> branches = new ArrayList<>(List.of("main"));

        GitLabProject project = new GitLabProject(1L, "team/app", "app", "main", branches);
        branches.add("prod");

        assertThat(project.branches()).containsExactly("main");
    }

    @Test
    void projectPageKopiertDieItems() {
        List<GitLabProject> items = new ArrayList<>();
        ProjectPage page = new ProjectPage(items, true);
        items.add(new GitLabProject(1L, "team/app", "app", "main", List.of()));

        assertThat(page.items()).isEmpty();
        assertThat(page.hasMore()).isTrue();
    }

    @Test
    void fehlerTraegtNurDieArtOhneUrsacheOderAntwort() {
        GitLabCallFailed failed = new GitLabCallFailed(Failure.UNAVAILABLE);

        assertThat(failed.failure()).isEqualTo(Failure.UNAVAILABLE);
        assertThat(failed.getMessage()).isEqualTo("UNAVAILABLE");
        assertThat(failed.getCause()).isNull();
    }
}
