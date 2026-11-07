package dev.openbrain.proposals.application.port;

/** The Vault could not be reached or read for a reason other than a refusal. Carries no detail that could hold a token. */
public class VaultUnavailableException extends RuntimeException {
    public VaultUnavailableException() {
        super("Vault is unavailable");
    }
}
