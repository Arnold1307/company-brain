package dev.openbrain.assistant.application;

import static dev.openbrain.identity.AccessScopeTestSupport.scopeOfAs;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import dev.openbrain.catalog.Catalog;
import dev.openbrain.catalog.CommitSha;
import dev.openbrain.catalog.ProjectSource;
import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.catalog.SourceRef;
import dev.openbrain.catalog.SourceKind;
import dev.openbrain.catalog.VaultSettings;
import dev.openbrain.changes.application.ListChanges;
import dev.openbrain.drift.application.FindingView;
import dev.openbrain.drift.application.ListFindings;
import dev.openbrain.identity.CurrentUser;
import dev.openbrain.identity.Role;
import dev.openbrain.identity.UserId;
import dev.openbrain.ingestion.application.port.GitRepositoryReader;
import dev.openbrain.knowledge.application.DocumentNotFound;
import dev.openbrain.knowledge.application.DocumentView;
import dev.openbrain.knowledge.application.ReadDocument;
import dev.openbrain.platform.ai.ChatModelGateway;
import dev.openbrain.platform.ai.PromptRef;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class DraftNoteTest {
    static final String NOTE = """
            ---
            title: "Retouren"
            ---

            # Retouren

            ## Frist

            Die Frist ist 14 Tage.

            Die Frist beginnt mit dem Erhalt der Ware.

            ## Ausnahmen

            Keine Ausnahmen.
            """;
    private static final String COMMIT = "a".repeat(40);

    private final UserId userId = new UserId(71);
    private final SourceId vaultId = new SourceId(10);
    private final SourceId foreignProjectId = new SourceId(20);
    private final CurrentUser user = new CurrentUser(userId, "person@example.test", "Person", Role.USER);
    private final Catalog catalog = mock(Catalog.class);
    private final ListChanges changes = mock(ListChanges.class);
    private final ListFindings findings = mock(ListFindings.class);
    private final GetChat chats = mock(GetChat.class);
    private final ReadDocument documents = mock(ReadDocument.class);
    private final GitRepositoryReader repository = mock(GitRepositoryReader.class);
    private final ChatModelGateway ai = mock(ChatModelGateway.class);
    private DraftNote service;

    @BeforeEach
    void setUp() {
        when(catalog.vault()).thenReturn(new SourceRef(vaultId, SourceKind.VAULT, "org/vault"));
        when(catalog.vaultSettings()).thenReturn(new VaultSettings("main", List.of(), List.of(), "inbox/"));
        service = new DraftNote(dev.openbrain.testsupport.CatalogHolders.fixed(catalog), changes, findings, chats,
                documents, repository, ai);
    }

    @Test
    void foreignFindingIsRejectedBeforeDraftGeneration() {
        var finding = mock(FindingView.class);
        when(finding.sources()).thenReturn(Set.of(vaultId, foreignProjectId));
        when(findings.findById(any(), eq(501L))).thenReturn(Optional.of(finding));

        assertThatThrownBy(() -> service.draft(scopeOfAs(userId, vaultId), user,
                new DraftNote.Request(new DraftNote.Origin("FINDING", 501), null)))
                .isInstanceOf(DraftNote.NotReadable.class);

        verifyNoInteractions(ai, documents, changes, chats, repository);
    }

    @Test
    void editsAnExistingNoteOutsideTheProposalFolderAndKeepsUnrelatedLines() throws Exception {
        givenFinding();
        givenExistingNote("fachlich/Retouren.md", NOTE);
        when(ai.structured(any(PromptRef.class), anyMap(), eq(DraftNote.Generated.class)))
                .thenReturn(new DraftNote.Generated("Retouren", null,
                        List.of(new DraftNote.SectionAnswer("Frist", "Die Frist beträgt 30 Tage."))));

        var draft = service.draft(scopeOfAs(userId, vaultId), user,
                new DraftNote.Request(new DraftNote.Origin("FINDING", 501), "fachlich/Retouren.md"));

        assertThat(draft.path()).isEqualTo("fachlich/Retouren.md");
        assertThat(draft.originalContent()).isEqualTo(NOTE);
        assertThat(draft.content()).isEqualTo(NOTE.replace(
                "Die Frist ist 14 Tage.\n\nDie Frist beginnt mit dem Erhalt der Ware.\n", "Die Frist beträgt 30 Tage.\n"));
        assertThat(draft.content()).contains("Die Frist beträgt 30 Tage.", "## Ausnahmen", "Keine Ausnahmen.");
        assertThat(draft.baseCommit()).isEqualTo(new CommitSha(COMMIT));
    }

    @Test
    void rejectsAnswerThatNamesASectionThatDoesNotExist() throws Exception {
        givenFinding();
        givenExistingNote("fachlich/Retouren.md", NOTE);
        when(ai.structured(any(PromptRef.class), anyMap(), eq(DraftNote.Generated.class)))
                .thenReturn(new DraftNote.Generated("Retouren", null,
                        List.of(new DraftNote.SectionAnswer("Gibt es nicht", "neu"))));

        assertThatThrownBy(() -> service.draft(scopeOfAs(userId, vaultId), user,
                new DraftNote.Request(new DraftNote.Origin("FINDING", 501), "fachlich/Retouren.md")))
                .isInstanceOf(DraftNote.DraftRejected.class);
    }

    @Test
    void rejectsAnswerThatWouldAddAHeadingInsideASection() throws Exception {
        givenFinding();
        givenExistingNote("fachlich/Retouren.md", NOTE);
        when(ai.structured(any(PromptRef.class), anyMap(), eq(DraftNote.Generated.class)))
                .thenReturn(new DraftNote.Generated("Retouren", null,
                        List.of(new DraftNote.SectionAnswer("Frist", "## Neuer Abschnitt\n\nText"))));

        assertThatThrownBy(() -> service.draft(scopeOfAs(userId, vaultId), user,
                new DraftNote.Request(new DraftNote.Origin("FINDING", 501), "fachlich/Retouren.md")))
                .isInstanceOf(DraftNote.DraftRejected.class);
    }

    @Test
    void newNoteOutsideTheProposalFolderIsForbiddenBeforeGeneration() throws Exception {
        givenFinding();
        when(documents.read(any(), any(), eq("fachlich/neu.md"), any())).thenThrow(new DocumentNotFound());

        assertThatThrownBy(() -> service.draft(scopeOfAs(userId, vaultId), user,
                new DraftNote.Request(new DraftNote.Origin("FINDING", 501), "fachlich/neu.md")))
                .isInstanceOf(DraftNote.PathForbidden.class);
        verifyNoInteractions(ai);
    }

    @Test
    void pathsOutsideThePathRulesAreForbiddenEvenForExistingNotes() throws Exception {
        givenFinding();

        assertThatThrownBy(() -> service.draft(scopeOfAs(userId, vaultId), user,
                new DraftNote.Request(new DraftNote.Origin("FINDING", 501), ".obsidian/app.md")))
                .isInstanceOf(DraftNote.PathForbidden.class);
        verifyNoInteractions(ai, repository);
    }

    @Test
    void newNoteDefaultsToTheProposalFolderAndHasNoFrontmatter() throws Exception {
        givenFinding();
        when(documents.read(any(), any(), anyString(), any())).thenThrow(new DocumentNotFound());
        givenReadme();
        when(ai.structured(any(PromptRef.class), anyMap(), eq(DraftNote.Generated.class)))
                .thenReturn(new DraftNote.Generated("Retouren", "# Retouren\n\nNeue Notiz.", null));

        var draft = service.draft(scopeOfAs(userId, vaultId), user,
                new DraftNote.Request(new DraftNote.Origin("FINDING", 501), null));

        assertThat(draft.path()).startsWith("inbox/").endsWith("-501.md");
        assertThat(draft.originalContent()).isEmpty();
        assertThat(draft.content()).isEqualTo("# Retouren\n\nNeue Notiz.\n");
        verifyNoInteractions(repository);
    }

    private void givenFinding() throws Exception {
        var finding = mock(FindingView.class);
        when(finding.sources()).thenReturn(Set.of(vaultId));
        when(finding.title()).thenReturn("Frist");
        when(findings.findById(any(), eq(501L))).thenReturn(Optional.of(finding));
    }

    private void givenExistingNote(String path, String text) throws Exception {
        DocumentView note = mock(DocumentView.class);
        when(note.commit()).thenReturn(COMMIT);
        when(note.path()).thenReturn(path);
        when(documents.read(any(), eq(vaultId), eq(path), eq(RefKind.MAIN))).thenReturn(note);
        when(repository.readFile(any(ProjectSource.class), eq(new CommitSha(COMMIT)), eq(path)))
                .thenReturn(Optional.of(text));
    }

    private void givenReadme() {
        DocumentView readme = mock(DocumentView.class);
        when(readme.commit()).thenReturn(COMMIT);
        when(documents.read(any(), eq(vaultId), eq("README.md"), eq(RefKind.MAIN))).thenReturn(readme);
    }
}
