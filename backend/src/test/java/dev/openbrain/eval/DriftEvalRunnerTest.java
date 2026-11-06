package dev.openbrain.eval;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class DriftEvalRunnerTest {
    @Test
    void syntheticCorpusHasRequiredBalanceAndCategoryCoverage() {
        var cases = DriftEvalRunner.load(Path.of("src/test/resources/fixtures/drift-eval"));

        assertThat(cases).hasSizeGreaterThanOrEqualTo(40);
        assertThat(cases.stream().filter(c -> c.expected() == null).count()).isGreaterThanOrEqualTo(20);
        for (String type : DriftEvalRunner.FINDING_TYPES) {
            assertThat(cases.stream().filter(c -> type.equals(c.expected())).count()).as(type)
                    .isGreaterThanOrEqualTo(5);
        }
    }

    @Test
    void metricsDistinguishAccuracyAndPerFindingPrecisionRecall() {
        var metrics = DriftEvalRunner.metrics(
                java.util.Arrays.asList("WIDERSPRUCH", null, "FACHLICH_FEHLT"),
                java.util.Arrays.asList("WIDERSPRUCH", "WIDERSPRUCH", null));

        assertThat(metrics.accuracy()).isEqualTo(1.0 / 3.0);
        var contradiction = metrics.byType().getOrDefault("WIDERSPRUCH",
                new DriftEvalRunner.TypeMetrics(0, 0, 0, 0, 0));
        assertThat(contradiction.precision()).isEqualTo(0.5);
        assertThat(contradiction.recall()).isEqualTo(1.0);
    }
}
