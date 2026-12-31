package dev.openbrain.platform.ai;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Opt-in onto company-mcp. Without a token the configured OpenAI-compatible endpoint stays in place.
 * In gateway mode {@code AI_BASE_URL} must end at {@code /llm/v1}.
 */
@ConfigurationProperties(prefix = "open-brain.ai.gateway")
public class OpenBrainGatewayProperties {

    private String token = "";
    private String tenantId = "";
    private String alias = "standard";
    private String dataClass = "vertraulich";

    public boolean isGateway() {
        return token != null && !token.isBlank();
    }

    public String getToken() {
        return token;
    }

    public void setToken(String token) {
        this.token = token;
    }

    public String getTenantId() {
        return tenantId;
    }

    public void setTenantId(String tenantId) {
        this.tenantId = tenantId;
    }

    public String getAlias() {
        return alias;
    }

    public void setAlias(String alias) {
        this.alias = alias;
    }

    public String getDataClass() {
        return dataClass;
    }

    public void setDataClass(String dataClass) {
        this.dataClass = dataClass;
    }
}
