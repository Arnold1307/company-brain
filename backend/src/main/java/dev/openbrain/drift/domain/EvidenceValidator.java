package dev.openbrain.drift.domain;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** Validates model-provided quotations against source text; it never trusts model assertions by themselves. */
public final class EvidenceValidator {
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    public ValidationResult validate(DriftVerdict verdict, EvidenceSources sources) {
        if (verdict == null) return invalid("verdict is missing");
        if (!verdict.finding()) return new ValidationResult(true, "no finding");
        if (verdict.type() == null) return invalid("finding type is missing");
        for (Quote quote : verdict.quotes()) {
            if (quote == null || quote.source() == null || quote.path() == null || quote.ref() == null
                    || quote.commit() == null || quote.text() == null || quote.text().isBlank()) {
                return invalid("quote is incomplete");
            }
            EvidenceSources.Text source = sources.text(new SourceRefKey(quote.source(), quote.path(), quote.ref()));
            if (source == null || source.sections().stream().noneMatch(section -> containsNormalized(section, quote.text()))) {
                return invalid("quote does not match source text");
            }
            if (!source.commit().equals(quote.commit().value())) return invalid("quote commit does not match the source snapshot");
        }
        return switch (verdict.type()) {
            case WIDERSPRUCH -> contradiction(verdict.quotes(), sources);
            case FACHLICH_FEHLT, TECHNIK_FEHLT -> gap(verdict, sources);
            case DOKU_NICHT_GEPFLEGT -> invalid("documentation gaps are determined deterministically");
        };
    }

    /** Exactly one quote from the change and one from a different (vault) source text. */
    private static ValidationResult contradiction(List<Quote> quotes, EvidenceSources sources) {
        if (quotes.size() != 2) return invalid("contradiction requires exactly two quotes");
        long fromChange = quotes.stream().filter(q -> key(q).equals(sources.change())).count();
        if (fromChange != 1) return invalid("contradiction requires one quote from the change and one from a note");
        return new ValidationResult(true, "verified");
    }

    /** A verified quote plus searched areas that the candidate search really covered. */
    private static ValidationResult gap(DriftVerdict verdict, EvidenceSources sources) {
        if (verdict.quotes().isEmpty()) return invalid("gap requires a verified quote");
        if (verdict.searchedAreas().isEmpty()) return invalid("gap requires a searched area");
        Set<String> searched = new HashSet<>(sources.searchedPaths());
        for (SearchedArea area : verdict.searchedAreas()) {
            if (area == null || area.source() == null || !area.source().equals(sources.searchedSource())) {
                return invalid("searched area names a source that was not searched");
            }
            if (area.paths().isEmpty() || !searched.containsAll(area.paths())) {
                return invalid("searched area claims paths that were not searched");
            }
        }
        return new ValidationResult(true, "verified");
    }

    private static SourceRefKey key(Quote quote) { return new SourceRefKey(quote.source(), quote.path(), quote.ref()); }

    private static boolean containsNormalized(String source, String quote) {
        return normalize(source).contains(normalize(quote));
    }

    private static String normalize(String text) {
        return WHITESPACE.matcher(text).replaceAll(" ").trim();
    }

    private static ValidationResult invalid(String reason) { return new ValidationResult(false, reason); }

    public record ValidationResult(boolean ok, String reason) {}
}
