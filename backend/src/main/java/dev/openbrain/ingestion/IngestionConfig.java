package dev.openbrain.ingestion;

import dev.openbrain.catalog.CatalogChanged;
import dev.openbrain.catalog.CatalogHolder;
import dev.openbrain.ingestion.application.GetSourceStatus;
import dev.openbrain.ingestion.application.EmbedPendingChunks;
import dev.openbrain.ingestion.application.HandleWebhook;
import dev.openbrain.ingestion.application.ReconcileAll;
import dev.openbrain.ingestion.application.RecoverInterruptedSyncs;
import dev.openbrain.ingestion.application.SyncSource;
import dev.openbrain.ingestion.application.port.GitRepositoryReader;
import dev.openbrain.ingestion.application.port.SyncStates;
import dev.openbrain.knowledge.KnowledgeWriter;
import dev.openbrain.platform.StatusContributor;
import dev.openbrain.platform.SecretScanner;
import dev.openbrain.platform.ai.EmbeddingGateway;
import dev.openbrain.platform.jobs.JobQueue;
import java.time.Clock;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import tools.jackson.databind.json.JsonMapper;

/**
 * Wires the sync use cases. At startup, before the job worker starts, snapshots left BUILDING by a crash are marked
 * failed. Once the application is up it queues a reconcile (a fresh installation would otherwise wait until the night
 * for its first sync); the nightly run follows {@code open-brain.sync.reconcile-cron}.
 */
@Configuration(proxyBeanMethods = false)
class IngestionConfig {

    private static final Logger LOG = LoggerFactory.getLogger(IngestionConfig.class);

    @Bean
    @org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
    dev.openbrain.ingestion.application.port.RemoteUrlResolver remoteUrlResolver(CatalogHolder catalogHolder) {
        return ref -> {
            String base = catalogHolder.require().gitlab().baseUrl();
            String clean = base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
            return clean + "/" + ref.project() + ".git";
        };
    }

    @Bean
    SyncSource syncSource(
            CatalogHolder catalogHolder,
            GitRepositoryReader reader,
            KnowledgeWriter writer,
            SyncStates states,
            ApplicationEventPublisher events,
            Clock clock) {
        return new SyncSource(catalogHolder, reader, writer, states, events::publishEvent, clock);
    }

    @Bean
    HandleWebhook handleWebhook(CatalogHolder catalogHolder, JobQueue queue, JsonMapper json, Clock clock) {
        return new HandleWebhook(catalogHolder, queue, json, clock);
    }

    @Bean
    ReconcileAll reconcileAll(CatalogHolder catalogHolder, JobQueue queue, Clock clock) {
        return new ReconcileAll(catalogHolder, queue, clock);
    }

    @Bean
    GetSourceStatus getSourceStatus(
            CatalogHolder catalogHolder, SyncStates states, KnowledgeWriter writer, List<StatusContributor> contributors) {
        return new GetSourceStatus(catalogHolder, states, writer, contributors);
    }

    @Bean
    RecoverInterruptedSyncs recoverInterruptedSyncs(KnowledgeWriter writer) {
        return new RecoverInterruptedSyncs(writer);
    }

    @Bean SecretScanner secretScanner() { return new SecretScanner(); }

    @Bean EmbedPendingChunks embedPendingChunks(
            CatalogHolder catalogHolder, KnowledgeWriter writer, EmbeddingGateway gateway, SecretScanner scanner, Clock clock) {
        return new EmbedPendingChunks(catalogHolder, writer, gateway, scanner, clock);
    }

    /** Runs when all beans exist and before lifecycle beans such as the job worker start. */
    @Bean
    SmartInitializingSingleton recoverAtStartup(RecoverInterruptedSyncs recover) {
        return recover::run;
    }

    @Bean
    ReconcileTriggers reconcileTriggers(
            ReconcileAll reconcile, @Value("${open-brain.jobs.enabled:true}") boolean jobs) {
        return new ReconcileTriggers(reconcile, jobs);
    }

    static final class ReconcileTriggers {
        private final ReconcileAll reconcile;
        private final boolean jobs;

        ReconcileTriggers(ReconcileAll reconcile, boolean jobs) {
            this.reconcile = reconcile;
            this.jobs = jobs;
        }

        @Scheduled(cron = "${open-brain.sync.reconcile-cron:0 0 2 * * *}")
        void nightly() {
            reconcile.run();
        }

        @EventListener(ApplicationReadyEvent.class)
        void atStartup() {
            if (jobs) {
                reconcile.run();
                LOG.info("Reconcile of all sources queued");
            }
        }

        @EventListener(CatalogChanged.class)
        void onCatalogChanged() {
            if (jobs) {
                reconcile.run();
            }
        }
    }
}
