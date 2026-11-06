package dev.openbrain.drift.domain;

import java.util.Map;
import java.util.regex.Pattern;

/** Validates model-provided quotations against source text; it never trusts model assertions by themselves. */
public final class EvidenceValidator {
    public ValidationResult validate(DriftVerdict verdict, Map<SourceRefKey, String> sourceTexts) {
        if (!verdict.finding()) return new ValidationResult(true, "no finding");
        if (verdict.type() == null) return new ValidationResult(false, "finding type is missing");
        for (Quote quote : verdict.quotes()) {
            String source = sourceTexts.get(new SourceRefKey(quote.source(), quote.path(), quote.ref()));
            if (source == null || quote.text().isBlank() || !containsNormalized(source, quote.text())) {
                return new ValidationResult(false, "quote does not match source text");
            }
        }
        return switch (verdict.type()) {
            case WIDERSPRUCH -> verdict.quotes().size() >= 2
                    ? new ValidationResult(true, "verified") : new ValidationResult(false, "contradiction requires two verified quotes");
            case FACHLICH_FEHLT, TECHNIK_FEHLT -> verdict.quotes().size() >= 1 && !verdict.searchedAreas().isEmpty()
                    ? new ValidationResult(true, "verified") : new ValidationResult(false, "gap requires a verified quote and searched area");
            case DOKU_NICHT_GEPFLEGT -> new ValidationResult(false, "documentation gaps are determined deterministically");
        };
    }

    private static boolean containsNormalized(String source, String quote) {
        return normalize(source).contains(normalize(quote));
    }

    private static String normalize(String text) {
        return Pattern.compile("\\s+").matcher(text).replaceAll(" ").trim();
    }

    public record ValidationResult(boolean ok, String reason) {}
}
