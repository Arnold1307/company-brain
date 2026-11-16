package dev.openbrain.mcpclient.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class McpTokenRulesTest {
    @Test void validInputsAreStripped() {
        assertThat(McpTokenRules.requireName("  Mein Server  ")).isEqualTo("Mein Server");
        assertThat(McpTokenRules.requireToken("  secret-123 ")).isEqualTo("secret-123");
        assertThat(McpTokenRules.requireMcpUrl(" https://mcp.example.test/mcp ")).isEqualTo("https://mcp.example.test/mcp");
        assertThat(McpTokenRules.optionalWebsite(" https://example.test ")).isEqualTo("https://example.test");
        assertThat(McpTokenRules.optionalWebsite("   ")).isNull();
    }

    @Test void privateAndLocalMcpUrlsAreRejected() {
        for (String blocked : new String[] {
            "http://localhost:8080/mcp",
            "http://127.0.0.1:8080/mcp",
            "http://10.0.0.1/mcp",
            "http://172.16.5.4/mcp",
            "http://192.168.1.10/mcp",
            "http://169.254.169.254/latest/meta-data",
            "http://[::1]:8080/mcp",
            "https://user:pass@mcp.example.test/mcp",
            "ftp://mcp.example.test/mcp"
        }) {
            assertThatThrownBy(() -> McpTokenRules.requireMcpUrl(blocked))
                    .as(blocked)
                    .isInstanceOf(McpTokenRules.InvalidMcpToken.class);
        }
    }

    @Test void blankFieldsAreRejected() {
        assertThatThrownBy(() -> McpTokenRules.requireName(" "))
                .isInstanceOf(McpTokenRules.InvalidMcpToken.class);
        assertThatThrownBy(() -> McpTokenRules.requireToken(""))
                .isInstanceOf(McpTokenRules.InvalidMcpToken.class);
        assertThatThrownBy(() -> McpTokenRules.requireMcpUrl(null))
                .isInstanceOf(McpTokenRules.InvalidMcpToken.class);
    }
}
