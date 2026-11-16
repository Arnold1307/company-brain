package dev.openbrain.catalog;

/** Thrown when an operation requires a configured catalog while setup is not yet complete. */
public class SetupRequiredException extends RuntimeException {

    public SetupRequiredException(String message) {
        super(message);
    }
}
