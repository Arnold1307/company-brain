package dev.openbrain.ingestion.domain;

/** Validation for repository-relative paths used by file-existence premises. */
public final class FilePremisePath {
    private FilePremisePath() {}

    public static String requireValid(String value) {
        if (value == null) {
            throw new IllegalArgumentException("Dateipfad ist erforderlich.");
        }
        String path = value.strip();
        if (path.isEmpty()
                || path.length() > 512
                || path.startsWith("/")
                || path.matches("^[A-Za-z]:.*")
                || path.contains("\\")
                || path.chars().anyMatch(Character::isISOControl)
                || java.util.Arrays.stream(path.split("/", -1))
                        .anyMatch(segment -> segment.isBlank() || segment.equals(".") || segment.equals(".."))) {
            throw new IllegalArgumentException("Dateipfad muss ein gültiger relativer Repository-Pfad sein.");
        }
        return path;
    }
}
