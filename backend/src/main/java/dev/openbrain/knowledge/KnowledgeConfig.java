package dev.openbrain.knowledge;

import dev.openbrain.knowledge.application.ReadBacklinks;
import dev.openbrain.knowledge.application.ReadDocument;
import dev.openbrain.knowledge.application.ReadGraph;
import dev.openbrain.knowledge.application.ReadVaultTree;
import dev.openbrain.knowledge.application.port.KnowledgeStore;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Wires the knowledge read use cases to the store. */
@Configuration(proxyBeanMethods = false)
class KnowledgeConfig {

    @Bean
    ReadDocument readDocument(KnowledgeStore store) {
        return new ReadDocument(store);
    }

    @Bean
    ReadVaultTree readVaultTree(KnowledgeStore store) {
        return new ReadVaultTree(store);
    }

    @Bean
    ReadBacklinks readBacklinks(KnowledgeStore store) {
        return new ReadBacklinks(store);
    }

    @Bean
    ReadGraph readGraph(KnowledgeStore store) {
        return new ReadGraph(store);
    }
}
