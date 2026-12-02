package dev.openbrain.docgen;

import dev.openbrain.catalog.CatalogHolder;
import dev.openbrain.docgen.adapter.out.GitCodeReader;
import dev.openbrain.docgen.adapter.out.JdbcDocRunStore;
import dev.openbrain.docgen.adapter.out.VaultDocTarget;
import dev.openbrain.docgen.adapter.out.ZipDocTarget;
import dev.openbrain.docgen.application.DiffDocRuns;
import dev.openbrain.docgen.application.GetDocRuns;
import dev.openbrain.docgen.application.PublishDocRun;
import dev.openbrain.docgen.application.RefreshAndRegenerate;
import dev.openbrain.docgen.application.RunDocGeneration;
import dev.openbrain.docgen.application.StartDocRun;
import dev.openbrain.docgen.application.port.CodeReader;
import dev.openbrain.docgen.application.port.DocRunStore;
import dev.openbrain.docgen.application.port.DocTarget;
import dev.openbrain.ingestion.application.port.GitRepositoryReader;
import dev.openbrain.knowledge.KnowledgeWriter;
import dev.openbrain.knowledge.application.ReadDocument;
import dev.openbrain.platform.SecretScanner;
import dev.openbrain.platform.ai.ChatModelGateway;
import dev.openbrain.platform.ai.PromptLibrary;
import dev.openbrain.platform.jobs.JobQueue;
import dev.openbrain.proposals.application.PublishBatchProposal;
import java.time.Clock;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionOperations;
import tools.jackson.databind.json.JsonMapper;

/** Spring configuration wiring the {@code docgen} module beans and job handler. */
@Configuration(proxyBeanMethods = false)
class DocGenConfig {

    @Bean
    CodeReader codeReader(GitRepositoryReader git) {
        return new GitCodeReader(git);
    }

    @Bean
    DocRunStore docRunStore(JdbcClient jdbc, TransactionOperations tx) {
        return new JdbcDocRunStore(jdbc, tx);
    }

    @Bean
    DocTarget vaultDocTarget(
            CatalogHolder catalogHolder,
            ReadDocument readDocument,
            KnowledgeWriter knowledgeWriter,
            PublishBatchProposal publishBatch) {
        return new VaultDocTarget(catalogHolder, readDocument, knowledgeWriter, publishBatch);
    }

    @Bean
    DocTarget zipDocTarget() {
        return new ZipDocTarget();
    }

    @Bean
    StartDocRun startDocRun(CatalogHolder catalogHolder, DocRunStore store, JobQueue queue, Clock clock) {
        return new StartDocRun(catalogHolder, store, queue, clock);
    }

    @Bean
    RefreshAndRegenerate refreshAndRegenerate(StartDocRun startDocRun, JobQueue queue, Clock clock) {
        return new RefreshAndRegenerate(startDocRun, queue, clock);
    }

    @Bean
    RunDocGeneration runDocGeneration(
            CatalogHolder catalogHolder,
            DocRunStore store,
            CodeReader codeReader,
            ChatModelGateway chat,
            PromptLibrary prompts,
            SecretScanner secrets,
            Clock clock,
            JsonMapper json,
            @Value("${open-brain.docgen.daily-file-limit:2000}") int dailyFileLimit) {
        return new RunDocGeneration(
                catalogHolder, store, codeReader, chat, prompts, secrets, clock, json, dailyFileLimit);
    }

    @Bean
    DiffDocRuns diffDocRuns(CatalogHolder catalogHolder, DocRunStore store, CodeReader codeReader) {
        return new DiffDocRuns(catalogHolder, store, codeReader);
    }

    @Bean
    GetDocRuns getDocRuns(DocRunStore store) {
        return new GetDocRuns(store);
    }

    @Bean
    PublishDocRun publishDocRun(DocRunStore store, List<DocTarget> targets) {
        return new PublishDocRun(store, targets);
    }
}
