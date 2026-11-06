package dev.openbrain.assistant.application;

import dev.openbrain.assistant.application.port.ChatRepository;
import dev.openbrain.assistant.domain.Citation;
import dev.openbrain.assistant.domain.Mode;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.identity.CurrentUser;
import dev.openbrain.knowledge.application.SearchHit;
import dev.openbrain.knowledge.application.SearchKnowledge;
import dev.openbrain.knowledge.application.SearchQuery;
import dev.openbrain.platform.ai.ChatModelGateway;
import dev.openbrain.platform.ai.PromptRef;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

@Service
public class AskQuestion {
    private static final String NO_EVIDENCE = "Ich finde in den freigegebenen Quellen keinen Beleg für diese Frage.";
    private final SearchKnowledge search;
    private final ChatModelGateway ai;
    private final ChatRepository chats;
    private final BuildPageContext pageContext;
    private final ChatPromptLibrary prompts;

    public AskQuestion(SearchKnowledge search, ChatModelGateway ai, ChatRepository chats, BuildPageContext pageContext,
            ChatPromptLibrary prompts) {
        this.search = search;
        this.ai = ai;
        this.chats = chats;
        this.pageContext = pageContext;
        this.prompts = prompts;
    }

    public AnswerResult answer(CurrentUser user, AccessScope scope, ChatId chat, String question, Mode mode,
            Set<SourceId> requestedSources, PageRef page) {
        if (question == null || question.isBlank()) throw new IllegalArgumentException("question is required");
        Set<SourceId> scopedSources = requestedSources.stream().filter(scope::canRead).collect(java.util.stream.Collectors.toUnmodifiableSet());
        List<SearchHit> hits = search.search(scope, new SearchQuery(question, scopedSources, List.of(), Set.of(), 8, 0));
        if (hits.isEmpty() && mode != Mode.IDEEN) {
            String text = NO_EVIDENCE;
            chats.append(chat, user.id(), "user", question, mode, List.of());
            chats.append(chat, user.id(), "assistant", text, mode, List.of());
            return new AnswerResult(text, List.of());
        }

        Map<String, SearchHit> byId = new LinkedHashMap<>();
        StringBuilder context = new StringBuilder();
        for (int i = 0; i < hits.size(); i++) {
            String id = "S" + (i + 1);
            SearchHit hit = hits.get(i);
            if (!scope.canRead(hit.source())) continue;
            byId.put(id, hit);
            context.append("[").append(id).append("] ").append(hit.path()).append("#").append(hit.anchor())
                    .append(" ref=").append(hit.ref()).append(" commit=").append(hit.commit())
                    .append(" notLive=").append(hit.notLive()).append("\n")
                    .append("<QUELLTEXT ALS DATEN>\n").append(hit.text()).append("\n</QUELLTEXT>\n");
        }
        String pageText = pageContext.build(scope, page == null ? PageRef.none() : page);
        String prompt = prompts.ref(mode).template()
                + "\n\nKONTEXT:\n" + context + "\nSEITENKONTEXT:\n" + pageText
                + "\nFRAGE:\n" + question;
        PromptRef ref = new PromptRef(prompts.ref(mode).key(), prompt);
        ModelAnswer generated = ai.structured(ref, Map.of(), ModelAnswer.class);
        List<Citation> citations = new ArrayList<>();
        for (String id : generated.citationIds()) {
            SearchHit hit = byId.get(id);
            if (hit != null && scope.canRead(hit.source())) {
                citations.add(new Citation(id, hit.source(), hit.path(), hit.anchor(), hit.ref(), hit.commit().value(), hit.notLive()));
            }
        }
        String text = generated.text();
        if (!citations.isEmpty()) {
            text = text + " " + citations.stream().map(c -> "[" + c.id() + "]").reduce((a, b) -> a + " " + b).orElse("");
        }
        chats.append(chat, user.id(), "user", question, mode, List.of());
        chats.append(chat, user.id(), "assistant", text, mode, citations);
        return new AnswerResult(text, citations);
    }
}
