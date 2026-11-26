package dev.openbrain.platform.ai;

import dev.openbrain.catalog.AiSettings;
import dev.openbrain.catalog.CatalogHolder;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.restclient.RestClientCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import reactor.core.publisher.Flux;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(OpenBrainGatewayProperties.class)
public class AiGatewayConfig {

    @Bean
    PromptLibrary promptLibrary() {
        return new PromptLibrary();
    }

    @Bean
    OpenBrainGatewayHeaders openBrainGatewayHeaders(OpenBrainGatewayProperties properties) {
        return new OpenBrainGatewayHeaders(properties);
    }

    @Bean
    RestClientCustomizer openBrainGatewayRestClientCustomizer(OpenBrainGatewayHeaders headers) {
        return headers.restClientCustomizer();
    }

    @Bean
    ChatModelGateway chatModelGateway(
            CatalogHolder holder, PromptLibrary prompts, OpenBrainGatewayHeaders headers) {
        return new DynamicChatGateway(holder, prompts, headers);
    }

    @Bean
    EmbeddingGateway embeddingGateway(CatalogHolder holder, OpenBrainGatewayHeaders headers) {
        return new DynamicEmbeddingGateway(holder, headers);
    }

    private static final class DynamicChatGateway implements ChatModelGateway {
        private record CachedChat(AiSettings settings, SpringAiChatGateway gateway) {}

        private final CatalogHolder holder;
        private final PromptLibrary prompts;
        private final OpenBrainGatewayHeaders headers;
        private final AtomicReference<@Nullable CachedChat> cached = new AtomicReference<>();

        DynamicChatGateway(CatalogHolder holder, PromptLibrary prompts, OpenBrainGatewayHeaders headers) {
            this.holder = holder;
            this.prompts = prompts;
            this.headers = headers;
        }

        @Override
        public <T> T structured(PromptRef prompt, Map<String, Object> vars, Class<T> type) {
            return delegate().structured(prompt, vars, type);
        }

        @Override
        public Flux<String> stream(PromptRef prompt, List<ChatTurn> turns) {
            return Flux.defer(() -> delegate().stream(prompt, turns));
        }

        private SpringAiChatGateway delegate() {
            AiSettings current = holder.require().ai();
            CachedChat existing = cached.get();
            if (existing != null && existing.settings().equals(current)) {
                return existing.gateway();
            }
            synchronized (this) {
                CachedChat rechecked = cached.get();
                if (rechecked != null && rechecked.settings().equals(current)) {
                    return rechecked.gateway();
                }
                SpringAiChatGateway created = new SpringAiChatGateway(current, prompts, headers);
                cached.set(new CachedChat(current, created));
                return created;
            }
        }
    }

    private static final class DynamicEmbeddingGateway implements EmbeddingGateway {
        private record CachedEmbedding(AiSettings settings, SpringAiEmbeddingGateway gateway) {}

        private final CatalogHolder holder;
        private final OpenBrainGatewayHeaders headers;
        private final AtomicReference<@Nullable CachedEmbedding> cached = new AtomicReference<>();

        DynamicEmbeddingGateway(CatalogHolder holder, OpenBrainGatewayHeaders headers) {
            this.holder = holder;
            this.headers = headers;
        }

        @Override
        public List<float[]> embed(List<String> texts) {
            return delegate().embed(texts);
        }

        private SpringAiEmbeddingGateway delegate() {
            AiSettings current = holder.require().ai();
            CachedEmbedding existing = cached.get();
            if (existing != null && existing.settings().equals(current)) {
                return existing.gateway();
            }
            synchronized (this) {
                CachedEmbedding rechecked = cached.get();
                if (rechecked != null && rechecked.settings().equals(current)) {
                    return rechecked.gateway();
                }
                SpringAiEmbeddingGateway created = new SpringAiEmbeddingGateway(current, headers);
                cached.set(new CachedEmbedding(current, created));
                return created;
            }
        }
    }
}
