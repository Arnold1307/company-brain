package dev.openbrain.catalog;

import java.util.Map;

/** Where secrets and settings are read from. Production uses the process environment. */
@FunctionalInterface
public interface EnvSource {

    Map<String, String> variables();
}
