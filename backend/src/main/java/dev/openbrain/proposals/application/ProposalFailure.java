package dev.openbrain.proposals.application;

/** Safe, user-facing failures from submitting a vault proposal. */
public class ProposalFailure extends RuntimeException {
    public enum Code { VAULT_ACCESS_REQUIRED, INVALID_REQUEST, NO_WRITE_RIGHTS, PATH_FORBIDDEN, SECRET_FOUND, BASE_CHANGED, BRANCH_EXISTS }
    private final Code code;
    private final int line;

    public ProposalFailure(Code code) { this(code, 0); }
    public ProposalFailure(Code code, int line) { super(code.name()); this.code = code; this.line = line; }
    public Code code() { return code; }
    public int line() { return line; }
}
