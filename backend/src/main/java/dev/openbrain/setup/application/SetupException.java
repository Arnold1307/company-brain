package dev.openbrain.setup.application;

import java.util.Map;

/** Refused setup action with a structured machine-readable error code. */
public final class SetupException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public enum Code {
        SETUP_CODE_INVALID,
        TOO_MANY_ATTEMPTS,
        SETUP_DONE,
        GITLAB_PAT_INVALID,
        GITLAB_PAT_EXPIRED,
        GITLAB_SCOPE_MISSING,
        GITLAB_UNREACHABLE,
        SOURCES_INVALID,
        AI_PROBE_FAILED
    }

    private final Code code;
    private final String detail;
    private final Map<String, Object> properties;

    public SetupException(Code code, String detail) {
        this(code, detail, Map.of());
    }

    public SetupException(Code code, String detail, Map<String, Object> properties) {
        super(code.name(), null, false, false);
        this.code = code;
        this.detail = detail;
        this.properties = Map.copyOf(properties);
    }

    public Code code() {
        return code;
    }

    public String detail() {
        return detail;
    }

    public Map<String, Object> properties() {
        return properties;
    }
}
