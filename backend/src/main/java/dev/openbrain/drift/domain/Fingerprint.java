package dev.openbrain.drift.domain;

import dev.openbrain.catalog.CommitSha;
import dev.openbrain.catalog.SourceId;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

public record Fingerprint(String value) {

    public static Fingerprint of(FindingType type, Set<SourceId> sources, List<String> quotes) {
        String sourcePart = sources.stream().map(SourceId::value).sorted().map(String::valueOf)
                .collect(Collectors.joining(","));
        String quotePart = quotes.stream().map(Fingerprint::normalize).sorted().collect(Collectors.joining("\n"));
        return hash(type.name() + "\n" + sourcePart + "\n" + quotePart);
    }

    public static Fingerprint ofDocGap(SourceId source, CommitSha liveCommit) {
        return ofDocGap(source, liveCommit.value());
    }

    public static Fingerprint ofDocGap(SourceId source, String liveCommit) {
        return hash("DOKU_NICHT_GEPFLEGT\n" + source.value() + "\n" + liveCommit.trim());
    }

    private static String normalize(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFC).trim().toLowerCase(java.util.Locale.ROOT)
                .replaceAll("\\s+", " ");
    }

    private static Fingerprint hash(String value) {
        try {
            return new Fingerprint(HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }
}
