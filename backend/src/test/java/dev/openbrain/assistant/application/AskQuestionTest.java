package dev.openbrain.assistant.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import dev.openbrain.catalog.CommitSha;
import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.assistant.domain.Mode;
import dev.openbrain.assistant.application.port.ChatRepository;
import dev.openbrain.identity.AccessScopeTestSupport;
import dev.openbrain.identity.CurrentUser;
import dev.openbrain.identity.Role;
import dev.openbrain.identity.UserId;
import dev.openbrain.knowledge.application.Freshness;
import dev.openbrain.knowledge.application.SearchHit;
import dev.openbrain.knowledge.application.SearchKnowledge;
import dev.openbrain.platform.ai.ChatModelGateway;
import dev.openbrain.platform.ai.PromptRef;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

class AskQuestionTest {
    private final SearchKnowledge search = Mockito.mock(SearchKnowledge.class);
    private final ChatModelGateway ai = Mockito.mock(ChatModelGateway.class);
    private final ChatRepository chats = Mockito.mock(ChatRepository.class);
    private final BuildPageContext pageContext = Mockito.mock(BuildPageContext.class);
    private final SourceId shop = new SourceId(2);
    private final CurrentUser user = new CurrentUser(new UserId(1), "mara@example.test", "Mara", Role.USER);
    private AskQuestion ask;

    @BeforeEach void setup() {
        when(pageContext.build(any(), any())).thenReturn(PageContext.NONE);
        ask = new AskQuestion(search, ai, chats, pageContext, new ChatPromptLibrary());
    }

    @Test void noEvidenceDoesNotCallModelInQuestionMode() {
        when(search.search(any(), any())).thenReturn(List.of());
        var result = ask.answer(user, AccessScopeTestSupport.scopeOf(shop), new ChatId(7), "Unbelegte Frage", Mode.FRAGE,
                Set.of(shop), PageRef.none());
        assertThat(result.text()).contains("keinen Beleg");
        verify(ai, never()).structured(any(PromptRef.class), anyMap(), any());
    }

    @Test void ideaModeMayAnswerWithoutEvidence() {
        when(search.search(any(), any())).thenReturn(List.of());
        when(ai.structured(any(PromptRef.class), anyMap(), any())).thenReturn(new ModelAnswer("Als Idee: prüfen.", List.of()));
        var result = ask.answer(user, AccessScopeTestSupport.scopeOf(shop), new ChatId(7), "Idee?", Mode.IDEEN,
                Set.of(shop), PageRef.none());
        assertThat(result.text()).contains("Idee");
        verify(ai).structured(any(PromptRef.class), anyMap(), any());
    }

    @Test void citationsAreRestrictedToRetrievedSections() {
        var hit = new SearchHit(shop, "fachlich/Retouren.md", "frist", RefKind.LIVE,
                new CommitSha("a1f3c90000000000000000000000000000000000"), new Freshness(0, java.time.Instant.EPOCH), "14 Tage", 0.9, false);
        when(search.search(any(), any())).thenReturn(List.of(hit));
        when(ai.structured(any(PromptRef.class), anyMap(), any())).thenReturn(new ModelAnswer("14 Tage [S1].", List.of("S1", "FOREIGN")));
        var result = ask.answer(user, AccessScopeTestSupport.scopeOf(shop), new ChatId(7), "Wie lange?", Mode.FRAGE,
                Set.of(shop), PageRef.none());
        assertThat(result.citations()).hasSize(1);
        assertThat(result.citations().getFirst().path()).isEqualTo("fachlich/Retouren.md");
        assertThat(result.citations().getFirst().commit()).isEqualTo("a1f3c90000000000000000000000000000000000");
    }

    @Test void citationMarkersStayWhereTheModelPutThemAndUnknownOnesAreDropped() {
        var hit = new SearchHit(shop, "fachlich/Retouren.md", "frist", RefKind.LIVE,
                new CommitSha("a1f3c90000000000000000000000000000000000"), new Freshness(0, java.time.Instant.EPOCH), "14 Tage", 0.9, false);
        when(search.search(any(), any())).thenReturn(List.of(hit));
        when(ai.structured(any(PromptRef.class), anyMap(), any()))
                .thenReturn(new ModelAnswer("Die Frist [S1] beträgt 14 Tage [S9] laut Quelle.", List.of("S1", "S7")));
        var result = ask.answer(user, AccessScopeTestSupport.scopeOf(shop), new ChatId(7), "Wie lange?", Mode.FRAGE,
                Set.of(shop), PageRef.none());
        assertThat(result.text()).isEqualTo("Die Frist [S1] beträgt 14 Tage laut Quelle.");
        assertThat(result.citations()).extracting(citation -> citation.id()).containsExactly("S1");
    }
}
