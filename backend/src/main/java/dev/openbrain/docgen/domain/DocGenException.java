package dev.openbrain.docgen.domain;

import java.util.List;

/** Domain failure carrying a stable machine-readable code and optional Vault conflict paths. */
public final class DocGenException extends RuntimeException {

    public enum Code {
        DOCGEN_CODE_DISABLED,
        DOCGEN_TOO_LARGE,
        DOCGEN_LIMIT_REACHED,
        DOCGEN_NOT_FOUND,
        DOCGEN_NOT_READY,
        DOCGEN_CONFLICT
    }

    private final Code code;
    private final List<String> conflicts;

    public DocGenException(Code code, String message) {
        this(code, message, List.of());
    }

    public DocGenException(Code code, String message, List<String> conflicts) {
        super(message);
        this.code = code;
        this.conflicts = List.copyOf(conflicts);
    }

    public Code code() {
        return code;
    }

    public List<String> conflicts() {
        return conflicts;
    }
}
