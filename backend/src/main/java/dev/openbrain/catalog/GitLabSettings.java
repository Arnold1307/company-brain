package dev.openbrain.catalog;

/** GitLab settings. Token and webhook secret are resolved from the environment and never printed. */
public record GitLabSettings(String baseUrl, String serviceToken, String webhookSecret) {

    @Override
    public String toString() {
        return "GitLabSettings[baseUrl=" + baseUrl + ", serviceToken=***, webhookSecret=***]";
    }
}
