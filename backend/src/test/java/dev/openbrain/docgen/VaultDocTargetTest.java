package dev.openbrain.docgen;

import static dev.openbrain.identity.AccessScopeTestSupport.scopeOfAs;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import dev.openbrain.catalog.AiSettings;
import dev.openbrain.catalog.AuthSettings;
import dev.openbrain.catalog.Catalog;
import dev.openbrain.catalog.CatalogHolder;
import dev.openbrain.catalog.CommitSha;
import dev.openbrain.catalog.GitLabSettings;
import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.catalog.SourceKind;
import dev.openbrain.catalog.SourceRef;
import dev.openbrain.catalog.VaultSettings;
import dev.openbrain.docgen.adapter.out.VaultDocTarget;
import dev.openbrain.docgen.application.port.DocTarget;
import dev.openbrain.docgen.domain.DocFile;
import dev.openbrain.docgen.domain.DocGrouping;
import dev.openbrain.docgen.domain.DocRun;
import dev.openbrain.docgen.domain.DocRunId;
import dev.openbrain.docgen.domain.DocRunStatus;
import dev.openbrain.docgen.domain.DocTemplate;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.identity.CurrentUser;
import dev.openbrain.identity.Role;
import dev.openbrain.identity.UserId;
import dev.openbrain.knowledge.DocumentType;
import dev.openbrain.knowledge.KnowledgeWriter;
import dev.openbrain.knowledge.application.DocumentNotFound;
import dev.openbrain.knowledge.application.DocumentView;
import dev.openbrain.knowledge.application.Freshness;
import dev.openbrain.knowledge.application.ReadDocument;
import dev.openbrain.proposals.application.PublishBatchProposal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class VaultDocTargetTest {

    private static final SourceId VAULT_ID = new SourceId(1);
    private static final SourceId PROJECT_ID = new SourceId(2);
    private static final CommitSha VAULT_COMMIT = new CommitSha("a".repeat(40));
    private static final CommitSha CODE_COMMIT = new CommitSha("1234567" + "0".repeat(33));

    private ReadDocument readDocument;
    private KnowledgeWriter knowledgeWriter;
    private PublishBatchProposal publishBatch;
    private VaultDocTarget target;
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

        readDocument = mock(ReadDocument.class);
        knowledgeWriter = mock(KnowledgeWriter.class);
        publishBatch = mock(PublishBatchProposal.class);
        target = new VaultDocTarget(holder, readDocument, knowledgeWriter, publishBatch);
        user = new CurrentUser(new UserId(5), "mara@firma.de", "Mara", Role.USER);
        scope = scopeOfAs(user.id(), VAULT_ID, PROJECT_ID);
    }

    @Test
    void returnsConflictsWithoutPublishingWhenManualNoteExists() {
        when(readDocument.read(scope, VAULT_ID, "generiert/shop/spezifikation/index.md", RefKind.MAIN))
                .thenThrow(new DocumentNotFound());
        when(readDocument.read(scope, VAULT_ID, "generiert/shop/spezifikation/order.md", RefKind.MAIN))
                .thenReturn(vaultDoc("generiert/shop/spezifikation/order.md", Map.of("title", "Handgeschrieben")));

        DocTarget.PublishOutcome outcome = target.publish(scope, user, completedRun(), Map.of());

        assertThat(outcome).isInstanceOf(DocTarget.Conflicts.class);
        assertThat(((DocTarget.Conflicts) outcome).paths())
                .containsExactly("generiert/shop/spezifikation/order.md");
        verifyNoInteractions(publishBatch);
    }

    @Test
    void overwritesGeneratedNotesAndPublishesAllFilesInOneBatchCommit() {
        when(readDocument.read(scope, VAULT_ID, "generiert/shop/spezifikation/index.md", RefKind.MAIN))
                .thenThrow(new DocumentNotFound());
        when(readDocument.read(scope, VAULT_ID, "generiert/shop/spezifikation/order.md", RefKind.MAIN))
                .thenReturn(vaultDoc("generiert/shop/spezifikation/order.md", Map.of("generated", true)));
        when(knowledgeWriter.activeCommit(VAULT_ID, RefKind.MAIN)).thenReturn(Optional.of(VAULT_COMMIT));
        when(publishBatch.publish(any(), any(), any()))
                .thenReturn(new PublishBatchProposal.BatchReceipt(
                        99L, "open-brain/mara/doku-demo-shop-12", "b".repeat(40), "https://gitlab.example/mr"));

        DocTarget.PublishOutcome outcome = target.publish(scope, user, completedRun(), Map.of());

        assertThat(outcome).isInstanceOf(DocTarget.MergeRequest.class);
        var captor = ArgumentCaptor.forClass(PublishBatchProposal.BatchRequest.class);
        verify(publishBatch).publish(any(), any(), captor.capture());
        PublishBatchProposal.BatchRequest req = captor.getValue();
        assertThat(req.title()).isEqualTo("Doku aus demo/shop @ 1234567");
        assertThat(req.branchSlug()).isEqualTo("doku-demo-shop-12");
        var files = java.util.Objects.requireNonNull(req.files());
        assertThat(files).hasSize(2);
        assertThat(files.get(0).path()).isEqualTo("generiert/shop/spezifikation/index.md");
        assertThat(files.get(1).path()).isEqualTo("generiert/shop/spezifikation/order.md");
    }

    private static DocRun completedRun() {
        return new DocRun(
                new DocRunId(12),
                PROJECT_ID,
                "demo/shop",
                DocTemplate.SPEC,
                "VAULT",
                "generiert/shop/",
                CODE_COMMIT,
                null,
                DocRunStatus.DONE,
                null,
                0,
                5L,
                Instant.EPOCH,
                Instant.EPOCH,
                List.of(
                        new DocFile("spezifikation/index.md", "# Index", DocGrouping.sha256("# Index"), List.of()),
                        new DocFile("spezifikation/order.md", "# Order", DocGrouping.sha256("# Order"), List.of())));
    }

    private static DocumentView vaultDoc(String path, Map<String, Object> frontmatter) {
        return new DocumentView(
                VAULT_ID,
                path,
                RefKind.MAIN,
                DocumentType.NOTE,
                "Order",
                frontmatter,
                List.of(),
                List.of(),
                List.of(),
                VAULT_COMMIT.value(),
                VAULT_COMMIT.value(),
                "Mara",
                new Freshness(0, Instant.EPOCH));
    }
}
