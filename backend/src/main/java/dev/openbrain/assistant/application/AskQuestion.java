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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

@Service
public class AskQuestion {
    private static final String NO_EVIDENCE = "Ich finde in den freigegebenen Quellen keinen Beleg für diese Frage.";
    /** Upper bound for the characters of attached context put into one prompt. */
    static final int MAX_USER_CONTEXT = 40_000;
    /** A citation marker in the answer text, such as {@code [S1]}, optionally preceded by one space. */
    private static final Pattern MARKER = Pattern.compile(" ?\\[(S\\d+)]");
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
        return answer(user, scope, chat, question, mode, requestedSources, page, List.of());
    }

    public AnswerResult answer(CurrentUser user, AccessScope scope, ChatId chat, String question, String modeName,
            Set<SourceId> requestedSources, PageRef page, List<String> userContext) {
        return answer(user, scope, chat, question, Mode.valueOf(modeName), requestedSources, page, userContext);
    }

    /**
     * @param userContext plain-text blocks the person attached (circle, uploads); escaped here and capped in total
     *     size. They count as evidence for the answer only in the prompt; citations still refer to sources only.
     */
    public AnswerResult answer(CurrentUser user, AccessScope scope, ChatId chat, String question, Mode mode,
            Set<SourceId> requestedSources, PageRef page, List<String> userContext) {
        if (question == null || question.isBlank()) throw new IllegalArgumentException("question is required");
        Set<SourceId> scopedSources = requestedSources.stream().filter(scope::canRead)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
        List<SearchHit> hits = search.search(scope, new SearchQuery(question, scopedSources, List.of(), Set.of(), 8, 0))
                .stream().filter(hit -> scope.canRead(hit.source())).toList();
        StringBuilder context = new StringBuilder();
        for (String block : userContext) {
            if (context.length() + block.length() > MAX_USER_CONTEXT) break;
            context.append("<NUTZERKONTEXT>\n").append(UntrustedText.escape(block)).append("\n</NUTZERKONTEXT>\n");
        }
        if (hits.isEmpty() && mode != Mode.IDEEN && context.isEmpty()) {
            String text = NO_EVIDENCE;
            chats.append(chat, user.id(), "user", question, mode, List.of(), Set.of());
            chats.append(chat, user.id(), "assistant", text, mode, List.of(), Set.of());
            return new AnswerResult(text, List.of());
        }

        // Every source the answer is generated from; the answer stays hidden while any of them is revoked.
        Set<SourceId> usedSources = new LinkedHashSet<>();
        Map<String, SearchHit> byId = new LinkedHashMap<>();
        for (SearchHit hit : hits) {
            String id = "S" + (byId.size() + 1);
            byId.put(id, hit);
            usedSources.add(hit.source());
            String header = "[" + id + "] " + hit.path() + "#" + hit.anchor() + " ref=" + hit.ref()
                    + " commit=" + hit.commit().value() + " notLive=" + hit.notLive();
            context.append("<QUELLE>\n").append(UntrustedText.escape(header)).append('\n')
                    .append("<QUELLTEXT>\n").append(UntrustedText.escape(hit.text())).append("\n</QUELLTEXT>\n")
                    .append("</QUELLE>\n");
        }
        PageContext loadedPage = pageContext.build(scope, page == null ? PageRef.none() : page);
        loadedPage.sources().stream().filter(scope::canRead).forEach(usedSources::add);

        // Untrusted text enters only as template variables, never as template source, and is escaped inside its block.
        Map<String, Object> vars = Map.of(
                "context", context.isEmpty() ? "(keine freigegebenen Quellen gefunden)" : context.toString(),
                "pageContext", loadedPage.text().isEmpty() ? "(kein Seitenkontext)" : UntrustedText.escape(loadedPage.text()),
                "question", UntrustedText.escape(question));
        PromptRef ref = prompts.ref(mode);
        ModelAnswer generated = ai.structured(ref, vars, ModelAnswer.class);

        // Markers are kept where the model put them. Unknown ids are dropped from the text and from the citations.
        String raw = generated.text() == null ? "" : generated.text();
        Set<String> accepted = new LinkedHashSet<>();
        Matcher matcher = MARKER.matcher(raw);
        StringBuilder text = new StringBuilder();
        while (matcher.find()) {
            String id = matcher.group(1);
            if (byId.containsKey(id)) {
                accepted.add(id);
                matcher.appendReplacement(text, Matcher.quoteReplacement(matcher.group()));
            } else {
                matcher.appendReplacement(text, "");
            }
        }
        matcher.appendTail(text);
        for (String id : generated.citationIds()) {
            if (byId.containsKey(id)) accepted.add(id);
        }
        List<Citation> citations = new ArrayList<>();
        for (String id : accepted) {
            SearchHit hit = byId.get(id);
            if (hit != null) {
                citations.add(new Citation(id, hit.source(), hit.path(), hit.anchor(), hit.ref(), hit.commit().value(), hit.notLive()));
            }
        }
        String answer = text.toString().strip();
        chats.append(chat, user.id(), "user", question, mode, List.of(), Set.of());
        chats.append(chat, user.id(), "assistant", answer, mode, citations, usedSources);
        return new AnswerResult(answer, citations);
    }
}
