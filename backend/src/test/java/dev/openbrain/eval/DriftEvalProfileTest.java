package dev.openbrain.eval;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

class DriftEvalProfileTest {
    @Test
    @EnabledIfSystemProperty(named = "drift.eval.enabled", matches = "true")
    void writesOfflineSyntheticBaselineReport() {
        var cases = DriftEvalRunner.load(Path.of("src/test/resources/fixtures/drift-eval"));
        var metrics = DriftEvalRunner.evaluate(cases, ignored -> null);
        Path report = Path.of("target/eval/drift-report.md");

        DriftEvalRunner.writeReport(report, metrics);

        assertThat(metrics.cases()).isEqualTo(40);
        assertThat(report).exists();
    }
}
