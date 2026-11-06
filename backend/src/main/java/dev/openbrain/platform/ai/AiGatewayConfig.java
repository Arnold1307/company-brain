package dev.openbrain.platform.ai;

import dev.openbrain.catalog.Catalog;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class AiGatewayConfig {
    @Bean PromptLibrary promptLibrary() { return new PromptLibrary(); }
    @Bean ChatModelGateway chatModelGateway(Catalog catalog, PromptLibrary prompts) {
        return new SpringAiChatGateway(catalog.ai(), prompts);
    }
    @Bean EmbeddingGateway embeddingGateway(Catalog catalog) { return new SpringAiEmbeddingGateway(catalog.ai()); }
}
