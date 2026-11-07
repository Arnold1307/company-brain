package dev.openbrain.drift.adapter.out;

import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.drift.application.Candidate;
import dev.openbrain.drift.application.CandidateSet;
import dev.openbrain.drift.application.ChangeSubject;
import dev.openbrain.drift.application.port.DriftAnalyzer;
import dev.openbrain.drift.domain.DriftVerdict;
import dev.openbrain.drift.domain.EvidenceSources;
import dev.openbrain.drift.domain.EvidenceValidator;
import dev.openbrain.drift.domain.FindingType;
import dev.openbrain.drift.domain.Quote;
import dev.openbrain.drift.domain.SearchedArea;
import dev.openbrain.drift.domain.SourceRefKey;
import dev.openbrain.knowledge.application.SearchHit;
import dev.openbrain.platform.ai.AiInvalidOutputException;
import dev.openbrain.platform.ai.AiUnavailableException;
import dev.openbrain.platform.ai.ChatModelGateway;
import dev.openbrain.platform.ai.PromptLibrary;
import dev.openbrain.platform.ai.PromptRef;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Model adapter that treats all repository/vault text as untrusted data and verifies every emitted quote. */
@Component
public class AiDriftAnalyzer implements DriftAnalyzer {
    private static final Logger log = LoggerFactory.getLogger(AiDriftAnalyzer.class);
    /** Opening or closing delimiter tags of the data section; neutralised inside untrusted text. */
    private static final Pattern DELIMITER = Pattern.compile("(?i)<(/?)(change|candidates|candidate|searched)\\b");

    private final ChatModelGateway chat;
    private final EvidenceValidator validator = new EvidenceValidator();
    private final PromptRef prompt;

    public AiDriftAnalyzer(ChatModelGateway chat, PromptLibrary prompts) {
        this.chat = chat;
        this.prompt = prompts.load("drift-compare.v1");
    }

    @Override
    public DriftVerdict compare(ChangeSubject change, CandidateSet candidates) {
        List<FindingType> allowed = allowedTypes(change);
        if (allowed.isEmpty()) return noFinding();
        Map<String, Object> variables = new HashMap<>();
        variables.put("change", neutralise(change.text()));
        variables.put("changeSource", change.source().value());
        variables.put("changePath", attribute(change.path()));
        variables.put("changeRef", change.ref().name());
        variables.put("changeCommit", attribute(change.commit()));
        variables.put("mapped", change.mapped());
        variables.put("allowedTypes", allowed);
        SourceId searched = candidates.searchedSource();
        variables.put("searchedSource", searched == null ? "" : searched.value());
        variables.put("searchedPaths", candidates.searchedPaths().stream().map(AiDriftAnalyzer::neutralise)
                .collect(Collectors.joining("\n")));
        variables.put("candidates", candidates.candidates().stream().map(Candidate::hit)
                .map(AiDriftAnalyzer::candidateText).collect(Collectors.joining("\n")));
        ModelVerdict raw;
        try {
            raw = chat.structured(prompt, variables, ModelVerdict.class);
        } catch (AiInvalidOutputException invalid) {
            // Discarded and counted like a finding without valid evidence; a retry would most likely fail alike.
            return DriftVerdict.rejected();
        } catch (AiUnavailableException unavailable) {
            throw unavailable;
        } catch (RuntimeException failure) {
            // Only the class is logged: messages may echo prompt content.
            log.warn("Drift analysis failed with {}", failure.getClass().getName());
            throw new AiUnavailableException();
        }
        if (raw == null || !Boolean.TRUE.equals(raw.finding())) return noFinding();
        Optional<DriftVerdict> verdict = raw.toVerdict();
        if (verdict.isEmpty()) return DriftVerdict.rejected();
        if (!allowed.contains(verdict.get().type())) return noFinding();
        EvidenceValidator.ValidationResult result = validator.validate(verdict.get(), sources(change, candidates));
        if (!result.ok()) return DriftVerdict.rejected();
        return verdict.get();
    }

    static List<FindingType> allowedTypes(ChangeSubject change) {
        if ("CHANGELOG".equals(change.kind())) {
            if (!change.mapped() || "FIXED".equals(change.category())
                    || "SECURITY".equals(change.category()) || "OTHER".equals(change.category())) {
                return List.of(FindingType.WIDERSPRUCH);
            }
            return List.of(FindingType.WIDERSPRUCH, FindingType.FACHLICH_FEHLT);
        }
        return change.mapped()
                ? List.of(FindingType.WIDERSPRUCH, FindingType.TECHNIK_FEHLT)
                : List.of(FindingType.WIDERSPRUCH);
    }

    private static EvidenceSources sources(ChangeSubject change, CandidateSet candidates) {
        var sources = new EvidenceSources(new SourceRefKey(change.source(), change.path(), change.ref()),
                change.commit(), change.text(), candidates.searchedSource(), candidates.searchedPaths());
        for (Candidate candidate : candidates.candidates()) {
            SearchHit hit = candidate.hit();
            sources.add(new SourceRefKey(hit.source(), hit.path(), hit.ref()), hit.commit().value(), hit.text());
        }
        return sources;
    }

    private static String candidateText(SearchHit hit) {
        return "<candidate source=\"" + hit.source().value() + "\" path=\"" + attribute(hit.path())
                + "\" ref=\"" + hit.ref().name() + "\" commit=\"" + attribute(hit.commit().value()) + "\">\n"
                + neutralise(hit.text()) + "\n</candidate>";
    }

    /** Keeps untrusted text from closing or opening a data delimiter; quotes spanning such a tag will not verify. */
    static String neutralise(String text) {
        return DELIMITER.matcher(text).replaceAll("&lt;$1$2");
    }

    private static String attribute(String value) {
        return neutralise(value).replace("\"", "&quot;").replace("\n", " ");
    }

    private static DriftVerdict noFinding() { return new DriftVerdict(false, null, "", "", List.of(), List.of()); }

    /** Raw model output. Every field is optional so malformed output is rejected here, not reported as an outage. */
    record ModelVerdict(@Nullable Boolean finding, @Nullable FindingType type, @Nullable String title,
            @Nullable String text, @Nullable List<ModelQuote> quotes, @Nullable List<ModelArea> searchedAreas) {
        Optional<DriftVerdict> toVerdict() {
            FindingType kind = type;
            List<ModelQuote> modelQuotes = quotes;
            if (kind == null || modelQuotes == null) return Optional.empty();
            List<Quote> parsed = new ArrayList<>();
            for (ModelQuote quote : modelQuotes) {
                Optional<Quote> value = quote == null ? Optional.empty() : quote.toQuote();
                if (value.isEmpty()) return Optional.empty();
                parsed.add(value.get());
            }
            List<SearchedArea> areas = new ArrayList<>();
            List<ModelArea> modelAreas = searchedAreas;
            for (ModelArea area : modelAreas == null ? List.<ModelArea>of() : modelAreas) {
                Optional<SearchedArea> value = area == null ? Optional.empty() : area.toArea();
                if (value.isEmpty()) return Optional.empty();
                areas.add(value.get());
            }
            return Optional.of(new DriftVerdict(true, kind, title == null ? "" : title, text == null ? "" : text, parsed, areas));
        }
    }

    record ModelQuote(@Nullable Long source, @Nullable String path, @Nullable RefKind ref,
            @Nullable String commit, @Nullable String text) {
        Optional<Quote> toQuote() {
            Long id = source;
            String p = path;
            RefKind r = ref;
            String c = commit;
            String t = text;
            if (id == null || p == null || r == null || c == null || t == null) return Optional.empty();
            return Optional.of(new Quote(new SourceId(id), p, r, c, t));
        }
    }

    record ModelArea(@Nullable Long source, @Nullable List<String> paths, @Nullable List<String> rejectedCandidates) {
        Optional<SearchedArea> toArea() {
            Long id = source;
            List<String> p = paths;
            if (id == null || p == null || p.stream().anyMatch(Objects::isNull)) return Optional.empty();
            List<String> rejected = rejectedCandidates;
            return Optional.of(new SearchedArea(new SourceId(id), p,
                    rejected == null ? List.of() : rejected.stream().filter(Objects::nonNull).toList()));
        }
    }
}
