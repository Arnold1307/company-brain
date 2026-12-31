package dev.openbrain.eval;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.jspecify.annotations.Nullable;

/** Small, deterministic corpus loader/metric reporter. A Predictor must be explicitly supplied. */
public final class DriftEvalRunner {
    public static final List<String> FINDING_TYPES = List.of(
            "WIDERSPRUCH", "FACHLICH_FEHLT", "TECHNIK_FEHLT", "DOKU_NICHT_GEPFLEGT");

    private DriftEvalRunner() {}

    public static List<EvalCase> load(Path directory) {
        try (var paths = Files.list(directory)) {
            return paths.filter(path -> path.getFileName().toString().endsWith(".yaml"))
                    .sorted().map(DriftEvalRunner::read).toList();
        } catch (IOException e) {
            throw new IllegalStateException("Unable to read drift evaluation corpus", e);
        }
    }

    private static EvalCase read(Path path) {
        try (var input = Files.newInputStream(path)) {
            var options = new LoaderOptions();
            options.setMaxAliasesForCollections(0);
            Object loaded = new Yaml(new SafeConstructor(options)).load(input);
            if (!(loaded instanceof Map<?, ?> values)) throw new IllegalArgumentException("Expected YAML mapping: " + path);
            String id = required(values, "id");
            String change = required(values, "change");
            String notes = required(values, "notes");
            Object expectedValue = values.get("expected");
            @Nullable String expected = expectedValue == null || "none".equals(expectedValue.toString())
                    ? null : expectedValue.toString();
            if (expected != null && !FINDING_TYPES.contains(expected)) {
                throw new IllegalArgumentException("Unknown expected type in " + path);
            }
            return new EvalCase(id, change, notes, expected);
        } catch (IOException e) {
            throw new IllegalStateException("Unable to read evaluation case " + path, e);
        }
    }

    private static String required(Map<?, ?> values, String key) {
        Object value = values.get(key);
        if (!(value instanceof String text) || text.isBlank()) throw new IllegalArgumentException("Missing " + key);
        return text;
    }

    public static Metrics metrics(List<@Nullable String> expected, List<@Nullable String> predicted) {
        if (expected.size() != predicted.size()) throw new IllegalArgumentException("prediction count mismatch");
        int correct = 0;
        Map<String, Counts> counts = new LinkedHashMap<>();
        for (String type : FINDING_TYPES) counts.put(type, new Counts());
        for (int i = 0; i < expected.size(); i++) {
            String truth = expected.get(i);
            String guess = predicted.get(i);
            if (java.util.Objects.equals(truth, guess)) correct++;
            for (String type : FINDING_TYPES) {
                Counts count = Objects.requireNonNull(counts.get(type));
                boolean actual = type.equals(truth);
                boolean predictedType = type.equals(guess);
                if (actual && predictedType) count.tp++;
                else if (actual) count.fn++;
                else if (predictedType) count.fp++;
            }
        }
        Map<String, TypeMetrics> byType = new LinkedHashMap<>();
        counts.forEach((type, count) -> byType.put(type, new TypeMetrics(
                ratio(count.tp, count.tp + count.fp), ratio(count.tp, count.tp + count.fn), count.tp, count.fp, count.fn)));
        return new Metrics(expected.isEmpty() ? 0 : (double) correct / expected.size(), expected.size(), byType);
    }

    public static Metrics evaluate(List<EvalCase> cases, Predictor predictor) {
        List<@Nullable String> expected = new ArrayList<>(cases.size());
        List<@Nullable String> predicted = new ArrayList<>(cases.size());
        for (EvalCase evalCase : cases) {
            expected.add(evalCase.expected());
            predicted.add(predictor.predict(evalCase));
        }
        return metrics(expected, predicted);
    }

    public static void writeReport(Path target, Metrics metrics) {
        StringBuilder report = new StringBuilder("# Synthetic drift evaluation (offline baseline)\n\n")
                .append("This profile uses a deterministic no-finding predictor. It validates the corpus and metric/report pipeline; it does not measure a language model. No provider is called.\n\n")
                .append("Cases: ").append(metrics.cases()).append("  Accuracy: ")
                .append(String.format(java.util.Locale.ROOT, "%.3f", metrics.accuracy())).append("\n\n")
                .append("| Finding type | Precision | Recall | TP | FP | FN |\n|---|---:|---:|---:|---:|---:|\n");
        metrics.byType().forEach((type, value) -> report.append("| ").append(type).append(" | ")
                .append(String.format(java.util.Locale.ROOT, "%.3f", value.precision())).append(" | ")
                .append(String.format(java.util.Locale.ROOT, "%.3f", value.recall())).append(" | ")
                .append(value.truePositive()).append(" | ").append(value.falsePositive()).append(" | ")
                .append(value.falseNegative()).append(" |\n"));
        try {
            Files.createDirectories(target.getParent());
            Files.writeString(target, report);
        } catch (IOException e) {
            throw new IllegalStateException("Unable to write drift evaluation report", e);
        }
    }

    private static double ratio(int numerator, int denominator) { return denominator == 0 ? 0 : (double) numerator / denominator; }

    @FunctionalInterface
    public interface Predictor { @Nullable String predict(EvalCase evalCase); }

    public record EvalCase(String id, String change, String notes, @Nullable String expected) {}
    public record TypeMetrics(double precision, double recall, int truePositive, int falsePositive, int falseNegative) {}
    public record Metrics(double accuracy, int cases, Map<String, TypeMetrics> byType) {
        public Metrics { byType = Map.copyOf(byType); }
    }
    private static final class Counts { int tp; int fp; int fn; }
}
