package dev.openbrain.catalog;

import java.util.Map;

/** Where secrets referenced by the central configuration are read from. Production uses the process environment. */
@FunctionalInterface
public interface EnvSource {

    Map<String, String> variables();
}
