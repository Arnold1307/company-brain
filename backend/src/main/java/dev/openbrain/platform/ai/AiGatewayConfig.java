package dev.openbrain.platform.ai;

import dev.openbrain.catalog.AiSettings;
import dev.openbrain.catalog.CatalogHolder;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import reactor.core.publisher.Flux;

@Configuration(proxyBeanMethods = false)
public class AiGatewayConfig {

    @Bean
    PromptLibrary promptLibrary() {
        return new PromptLibrary();
    }

    @Bean
    ChatModelGateway chatModelGateway(CatalogHolder holder, PromptLibrary prompts) {
        return new DynamicChatGateway(holder, prompts);
    }

    @Bean
    EmbeddingGateway embeddingGateway(CatalogHolder holder) {
        return new DynamicEmbeddingGateway(holder);
    }

    private static final class DynamicChatGateway implements ChatModelGateway {
        private record CachedChat(AiSettings settings, SpringAiChatGateway gateway) {}

        private final CatalogHolder holder;
        private final PromptLibrary prompts;
        private final AtomicReference<@Nullable CachedChat> cached = new AtomicReference<>();

        DynamicChatGateway(CatalogHolder holder, PromptLibrary prompts) {
            this.holder = holder;
            this.prompts = prompts;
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
                SpringAiChatGateway created = new SpringAiChatGateway(current, prompts);
                cached.set(new CachedChat(current, created));
                return created;
            }
        }
    }

    private static final class DynamicEmbeddingGateway implements EmbeddingGateway {
        private record CachedEmbedding(AiSettings settings, SpringAiEmbeddingGateway gateway) {}

        private final CatalogHolder holder;
        private final AtomicReference<@Nullable CachedEmbedding> cached = new AtomicReference<>();

        DynamicEmbeddingGateway(CatalogHolder holder) {
            this.holder = holder;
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
                SpringAiEmbeddingGateway created = new SpringAiEmbeddingGateway(current);
                cached.set(new CachedEmbedding(current, created));
                return created;
            }
        }
    }
}
