package dev.openbrain.catalog;

import java.util.List;

/** The central configuration is unusable. The message lists every problem found and never contains secret values. */
public class InvalidCatalogException extends RuntimeException {

    public InvalidCatalogException(String message) {
        super(message);
    }

    public static InvalidCatalogException of(String file, List<String> problems) {
        return new InvalidCatalogException("Invalid configuration " + file + ":\n- " + String.join("\n- ", problems));
    }
}
