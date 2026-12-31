package dev.openbrain.proposals;

import dev.openbrain.catalog.CatalogHolder;
import dev.openbrain.identity.PatVault;
import dev.openbrain.identity.GitLabProposalAccess;
import dev.openbrain.platform.SecretScanner;
import dev.openbrain.proposals.application.PublishBatchProposal;
import dev.openbrain.proposals.application.PublishProposal;
import dev.openbrain.knowledge.application.ReadDocument;
import dev.openbrain.proposals.application.port.ProposalRepository;
import dev.openbrain.proposals.application.port.VaultProposalPublisher;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class ProposalConfig {
    @Bean PublishProposal publishProposal(CatalogHolder catalogHolder, GitLabProposalAccess connection, PatVault pats,
            VaultProposalPublisher publisher, SecretScanner scanner, Clock clock, ReadDocument readDocument,
            ProposalRepository proposals) {
        return new PublishProposal(catalogHolder, connection, pats, publisher, scanner, clock, readDocument, proposals);
    }

    @Bean PublishBatchProposal publishBatchProposal(CatalogHolder catalogHolder, GitLabProposalAccess connection, PatVault pats,
            VaultProposalPublisher publisher, SecretScanner scanner, ProposalRepository proposals) {
        return new PublishBatchProposal(catalogHolder, connection, pats, publisher, scanner, proposals);
    }
}
