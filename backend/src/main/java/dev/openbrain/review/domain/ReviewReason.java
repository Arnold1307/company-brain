package dev.openbrain.review.domain;

/** One reason a merge-request diff is not approved. {@code specPath} and {@code quote} are empty for gate failures. */
public record ReviewReason(String code, String summary, String specPath, String quote) {

    public ReviewReason {
        code = code == null ? "" : code;
        summary = summary == null ? "" : summary;
        specPath = specPath == null ? "" : specPath;
        quote = quote == null ? "" : quote;
    }
}
