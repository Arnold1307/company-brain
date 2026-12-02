package dev.openbrain.proposals;

import static dev.openbrain.identity.AccessScopeTestSupport.scopeOfAs;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import dev.openbrain.catalog.AiSettings;
import dev.openbrain.catalog.AuthSettings;
import dev.openbrain.catalog.Catalog;
import dev.openbrain.catalog.CatalogHolder;
import dev.openbrain.catalog.CommitSha;
import dev.openbrain.catalog.GitLabSettings;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.catalog.SourceKind;
import dev.openbrain.catalog.SourceRef;
import dev.openbrain.catalog.VaultSettings;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.identity.CurrentUser;
import dev.openbrain.identity.GitLabIdentity;
import dev.openbrain.identity.GitLabProposalAccess;
import dev.openbrain.identity.PatVault;
import dev.openbrain.identity.Role;
import dev.openbrain.identity.UserId;
import dev.openbrain.platform.SecretScanner;
import dev.openbrain.proposals.application.ProposalFailure;
import dev.openbrain.proposals.application.PublishBatchProposal;
import dev.openbrain.proposals.application.port.ProposalRepository;
import dev.openbrain.proposals.application.port.VaultProposalPublisher;
import dev.openbrain.proposals.domain.Proposal;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class PublishBatchProposalTest {

    private static final SourceId VAULT_ID = new SourceId(1);
    private static final CommitSha BASE = new CommitSha("a".repeat(40));
    private static final CommitSha HEAD = new CommitSha("b".repeat(40));

    private GitLabProposalAccess connection;
    private PatVault pats;
    private VaultProposalPublisher publisher;
    private ProposalRepository repository;
    private PublishBatchProposal batch;
    private CurrentUser user;
    private AccessScope scope;

    @BeforeEach
    void setUp() {
        Catalog catalog = new Catalog(
                new SourceRef(VAULT_ID, SourceKind.VAULT, "demo/vault"),
                new VaultSettings("main", List.of("**/*.md"), List.of(), "inbox/", List.of()),
                List.of(),
                new AiSettings("https://ai.example/v1", "k", "gpt", "emb", 1024, 200),
                new GitLabSettings("https://gitlab.example", "pat", ""),
                new AuthSettings(true));
        CatalogHolder holder = new CatalogHolder(() -> Optional.of(catalog), e -> {});
        holder.initSilently();

        connection = mock(GitLabProposalAccess.class);
        pats = mock(PatVault.class);
        publisher = mock(VaultProposalPublisher.class);
        repository = mock(ProposalRepository.class);
        batch = new PublishBatchProposal(holder, connection, pats, publisher, new SecretScanner(), repository);
        user = new CurrentUser(new UserId(4), "mara@firma.de", "Mara", Role.USER);
        scope = scopeOfAs(user.id(), VAULT_ID);

        when(connection.canPropose(user.id())).thenReturn(true);
        when(pats.identityOf(user.id())).thenReturn(Optional.of(new GitLabIdentity(7, "Mara", "Mara")));
        when(pats.patOf(user.id())).thenReturn("glpat-test-token-1234567890");
    }

    @Test
    void publishesMultiFileCommitOutsideInboxWithSanitizedBranch() {
        when(publisher.publish(any()))
                .thenReturn(new VaultProposalPublisher.Published("open-brain/mara/doku-demo-shop-3", HEAD));
        when(repository.save(any(), any(), any(), any(), any(), any()))
                .thenReturn(new Proposal(11L, user.id(), "generiert/shop/index.md", "open-brain/mara/doku-demo-shop-3", BASE, HEAD, "docgen/3"));

        var receipt = batch.publish(scope, user, new PublishBatchProposal.BatchRequest(
                "Doku aus demo/shop",
                "Beschreibung",
                "doku-demo-shop-3",
                List.of(
                        new ProposalCommit.FileChange("generiert/shop/index.md", "# Index"),
                        new ProposalCommit.FileChange("generiert/shop/order.md", "# Order")),
                BASE,
                "docgen/3"));

        assertThat(receipt.branch()).isEqualTo("open-brain/mara/doku-demo-shop-3");
        assertThat(receipt.url()).contains("open-brain/mara/doku-demo-shop-3");
        var captor = ArgumentCaptor.forClass(ProposalCommit.class);
        verify(publisher).publish(captor.capture());
        assertThat(captor.getValue().allowOutsideProposalFolder()).isTrue();
        assertThat(captor.getValue().files()).hasSize(2);
    }

    @Test
    void blocksSecretsAndForbiddenPathsBeforeTouchingPat() {
        assertThatThrownBy(() -> batch.publish(scope, user, new PublishBatchProposal.BatchRequest(
                "Doku",
                "Desc",
                "slug",
                List.of(new ProposalCommit.FileChange("generiert/shop/index.md", "glpat-abcdefghijklmnopqrstuv")),
                BASE,
                "docgen/1")))
                .isInstanceOf(ProposalFailure.class)
                .extracting(e -> ((ProposalFailure) e).code())
                .isEqualTo(ProposalFailure.Code.SECRET_FOUND);

        assertThatThrownBy(() -> batch.publish(scope, user, new PublishBatchProposal.BatchRequest(
                "Doku",
                "Desc",
                "slug",
                List.of(new ProposalCommit.FileChange(".obsidian/app.md", "# Bad")),
                BASE,
                "docgen/1")))
                .isInstanceOf(ProposalFailure.class)
                .extracting(e -> ((ProposalFailure) e).code())
                .isEqualTo(ProposalFailure.Code.PATH_FORBIDDEN);
    }
}
