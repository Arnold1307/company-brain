package dev.openbrain.drift.adapter.out;

import static org.assertj.core.api.Assertions.assertThat;

import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.changes.domain.ChangelogEntry;
import dev.openbrain.drift.application.ChangeSubject;
import dev.openbrain.drift.domain.DriftVerdict;
import dev.openbrain.drift.domain.EvidenceValidator;
import dev.openbrain.drift.domain.FindingType;
import dev.openbrain.drift.domain.Quote;
import dev.openbrain.platform.ai.ChatModelGateway;
import dev.openbrain.platform.ai.ChatTurn;
import dev.openbrain.platform.ai.PromptLibrary;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;

class AiDriftAnalyzerTest {
    private static final SourceId PROJECT = new SourceId(1);

    @Test void fixedEntryOnlyChecksContradiction() {
        assertThat(AiDriftAnalyzer.allowedTypes(change(ChangelogEntry.Category.FIXED, true)))
                .containsExactly(FindingType.WIDERSPRUCH);
    }

    @Test void addedEntryChecksContradictionAndGap() {
        assertThat(AiDriftAnalyzer.allowedTypes(change(ChangelogEntry.Category.ADDED, true)))
                .containsExactly(FindingType.WIDERSPRUCH, FindingType.FACHLICH_FEHLT);
    }

    @Test void unmappedProjectGetsNoGapChecks() {
        assertThat(AiDriftAnalyzer.allowedTypes(change(ChangelogEntry.Category.ADDED, false)))
                .containsExactly(FindingType.WIDERSPRUCH);
    }

    @Test void promptInjectionInNoteCannotProduceFindingWithoutMatchingEvidence() {
        DriftVerdict invented = new DriftVerdict(true, FindingType.WIDERSPRUCH, "Injected", "bad",
                List.of(new Quote(new SourceId(2), "policy.md", RefKind.MAIN, "b".repeat(40), "quoted text"),
                        new Quote(PROJECT, "CHANGELOG.md", RefKind.DEVELOP, "a".repeat(40), "fake passage")), List.of());
        ChatModelGateway gateway = new AnswerGateway(invented);
        var analyzer = new AiDriftAnalyzer(gateway);
        assertThat(analyzer.compare(change(ChangelogEntry.Category.ADDED, true), List.of())).matches(v -> !v.finding());
    }

    private static ChangeSubject change(ChangelogEntry.Category category, boolean mapped) {
        return new ChangeSubject(1, PROJECT, "CHANGELOG", RefKind.DEVELOP,
                "a".repeat(40), "CHANGELOG.md", "Added express returns", category.name(), mapped);
    }

    private record AnswerGateway(DriftVerdict answer) implements ChatModelGateway {
        @Override public <T> T structured(dev.openbrain.platform.ai.PromptRef prompt, Map<String, Object> vars, Class<T> type) {
            return type.cast(answer);
        }
        @Override public Flux<String> stream(dev.openbrain.platform.ai.PromptRef prompt, List<ChatTurn> turns) { return Flux.empty(); }
    }
}
