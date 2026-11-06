package dev.openbrain.drift.adapter.out;

import dev.openbrain.drift.application.Candidate;
import dev.openbrain.drift.application.ChangeSubject;
import dev.openbrain.drift.application.port.DriftAnalyzer;
import dev.openbrain.drift.domain.DriftVerdict;
import dev.openbrain.drift.domain.EvidenceValidator;
import dev.openbrain.drift.domain.FindingType;
import dev.openbrain.drift.domain.Quote;
import dev.openbrain.drift.domain.SourceRefKey;
import dev.openbrain.knowledge.application.SearchHit;
import dev.openbrain.platform.ai.ChatModelGateway;
import dev.openbrain.platform.ai.AiUnavailableException;
import dev.openbrain.platform.ai.PromptLibrary;
import dev.openbrain.platform.ai.PromptRef;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/** Model adapter that treats all repository/vault text as untrusted data and verifies every emitted quote. */
@Component
public class AiDriftAnalyzer implements DriftAnalyzer {
    private final ChatModelGateway chat;
    private final EvidenceValidator validator;
    private final PromptRef prompt;

    public AiDriftAnalyzer(ChatModelGateway chat) {
        this.chat = chat;
        this.validator = new EvidenceValidator();
        try (var in = new ClassPathResource("prompts/drift-compare.v1.md").getInputStream()) {
            this.prompt = new PromptRef("drift-compare.v1", new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IllegalStateException("Drift analysis prompt is unavailable", e);
        }
    }

    @Override
    public DriftVerdict compare(ChangeSubject change, List<Candidate> candidates) {
        List<FindingType> allowed = allowedTypes(change);
        if (allowed.isEmpty()) return noFinding();
        Map<String, Object> variables = new HashMap<>();
        variables.put("change", change.text());
        variables.put("changePath", change.path());
        variables.put("mapped", change.mapped());
        variables.put("allowedTypes", allowed);
        variables.put("candidates", candidates.stream().map(Candidate::hit).map(AiDriftAnalyzer::candidateText).toList());
        DriftVerdict raw;
        try {
            raw = chat.structured(prompt, variables, DriftVerdict.class);
        } catch (AiUnavailableException unavailable) {
            throw unavailable;
        } catch (RuntimeException unavailableOrInvalid) {
            return noFinding();
        }
        if (raw == null || !raw.finding() || raw.type() == null || !allowed.contains(raw.type())) return noFinding();
        Map<SourceRefKey, String> sources = new HashMap<>();
        sources.put(new SourceRefKey(change.source(), change.path(), change.ref()), change.text());
        for (Candidate candidate : candidates) {
            SearchHit hit = candidate.hit();
            sources.put(new SourceRefKey(hit.source(), hit.path(), hit.ref()), hit.text());
        }
        EvidenceValidator.ValidationResult result = validator.validate(raw, sources);
        if (!result.ok()) return DriftVerdict.rejected();
        return raw;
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

    private static String candidateText(SearchHit hit) {
        return "source=" + hit.source().value() + " path=" + hit.path() + " ref=" + hit.ref()
                + " commit=" + hit.commit().value() + " content=<<<\n" + hit.text() + "\n>>>";
    }

    private static DriftVerdict noFinding() { return new DriftVerdict(false, null, "", "", List.of(), List.of()); }
}
