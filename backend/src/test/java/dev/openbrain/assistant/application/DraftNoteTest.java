package dev.openbrain.assistant.application;

import static dev.openbrain.identity.AccessScopeTestSupport.scopeOfAs;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import dev.openbrain.catalog.Catalog;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.catalog.SourceRef;
import dev.openbrain.catalog.VaultSettings;
import dev.openbrain.changes.application.ListChanges;
import dev.openbrain.drift.application.FindingView;
import dev.openbrain.drift.application.ListFindings;
import dev.openbrain.identity.CurrentUser;
import dev.openbrain.identity.Role;
import dev.openbrain.identity.UserId;
import dev.openbrain.knowledge.application.ReadDocument;
import dev.openbrain.platform.ai.ChatModelGateway;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class DraftNoteTest {
    private final UserId userId = new UserId(71);
    private final SourceId vaultId = new SourceId(10);
    private final SourceId foreignProjectId = new SourceId(20);
    private final Catalog catalog = mock(Catalog.class);
    private final ListChanges changes = mock(ListChanges.class);
    private final ListFindings findings = mock(ListFindings.class);
    private final GetChat chats = mock(GetChat.class);
    private final ReadDocument documents = mock(ReadDocument.class);
    private final ChatModelGateway ai = mock(ChatModelGateway.class);

    @Test
    void foreignFindingIsRejectedBeforeDraftGeneration() {
        when(catalog.vault()).thenReturn(new SourceRef(vaultId, dev.openbrain.catalog.SourceKind.VAULT, "org/vault"));
        when(catalog.vaultSettings()).thenReturn(new VaultSettings("main", java.util.List.of(), java.util.List.of(), "inbox/"));
        var finding = mock(FindingView.class);
        when(finding.sources()).thenReturn(Set.of(vaultId, foreignProjectId));
        when(findings.findById(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.eq(501L)))
                .thenReturn(Optional.of(finding));
        var service = new DraftNote(catalog, changes, findings, chats, documents, ai);
        var user = new CurrentUser(userId, "person@example.test", "Person", Role.USER);

        assertThatThrownBy(() -> service.draft(scopeOfAs(userId, vaultId), user,
                new DraftNote.Request(new DraftNote.Origin("FINDING", 501), null)))
                .isInstanceOf(DraftNote.NotReadable.class);

        verifyNoInteractions(ai, documents, changes, chats);
    }
}
