package dev.openbrain.drift.application;

import dev.openbrain.catalog.SourceId;
import dev.openbrain.drift.domain.Evidence;
import dev.openbrain.drift.domain.FindingCheckState;
import dev.openbrain.drift.domain.FindingId;
import dev.openbrain.drift.domain.FindingOrigin;
import dev.openbrain.drift.domain.FindingStatus;
import dev.openbrain.drift.domain.FindingStatusChange;
import dev.openbrain.drift.domain.FindingType;
import dev.openbrain.drift.domain.Quote;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.jspecify.annotations.Nullable;

public record FindingView(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) FindingId id,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) FindingType type,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Set<SourceId> sources,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) FindingOrigin origin,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) FindingStatus status,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String stage,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String title,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String text,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<Evidence> evidence,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<FindingStatusChange> history,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant createdAt,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<String> owners,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) FindingCheckState checkState,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true) @Nullable String difference) {
    public FindingView {
        sources = Set.copyOf(sources);
        evidence = List.copyOf(evidence);
        history = List.copyOf(history);
        owners = List.copyOf(owners);
    }

    public FindingView(
            FindingId id, FindingType type, Set<SourceId> sources, FindingOrigin origin,
            FindingStatus status, String stage, String title, String text, List<Evidence> evidence,
            List<FindingStatusChange> history, Instant createdAt, List<String> owners,
            FindingCheckState checkState) {
        this(id, type, sources, origin, status, stage, title, text, evidence, history, createdAt, owners, checkState,
                quoteDifference(evidence));
    }

    static @Nullable String quoteDifference(List<Evidence> evidence) {
        List<Quote> quotes = evidence.stream().filter(Quote.class::isInstance)
                .map(Quote.class::cast).limit(2).toList();
        if (quotes.size() < 2) return null;
        int[] left = quotes.get(0).text().codePoints().toArray();
        int[] right = quotes.get(1).text().codePoints().toArray();
        int start = 0;
        while (start < left.length && start < right.length && left[start] == right[start]) start++;
        if (start == left.length && start == right.length) return null;
        int leftEnd = left.length;
        int rightEnd = right.length;
        while (leftEnd > start && rightEnd > start && left[leftEnd - 1] == right[rightEnd - 1]) {
            leftEnd--;
            rightEnd--;
        }
        return fragment(left, start, leftEnd) + " <> " + fragment(right, start, rightEnd);
    }

    private static String fragment(int[] text, int start, int end) {
        if (start == end) return "(leer)";
        int length = Math.min(end - start, 80);
        String fragment = new String(text, start, length)
                .replace("\\", "\\\\").replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t");
        if (fragment.isBlank()) fragment = fragment.replace(" ", "\\u0020");
        return "\"" + fragment + (end - start > length ? "..." : "") + "\"";
    }
}
