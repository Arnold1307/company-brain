package dev.openbrain.docgen.domain;

/** Supported documentation generation templates. */
public enum DocTemplate {
    SPEC("spezifikation/"),
    TECH_DOCS("technik/"),
    CHANGE_EXPLAINER("aenderungen/");

    private final String prefix;

    DocTemplate(String prefix) {
        this.prefix = prefix;
    }

    public String prefix() {
        return prefix;
    }
}
