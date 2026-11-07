package dev.openbrain.proposals;

import dev.openbrain.catalog.Catalog;
import dev.openbrain.identity.PatVault;
import dev.openbrain.identity.GitLabProposalAccess;
import dev.openbrain.platform.SecretScanner;
import dev.openbrain.proposals.application.PublishProposal;
import dev.openbrain.knowledge.application.ReadDocument;
import dev.openbrain.proposals.application.port.ProposalRepository;
import dev.openbrain.proposals.application.port.VaultProposalPublisher;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class ProposalConfig {
    @Bean PublishProposal publishProposal(Catalog catalog, GitLabProposalAccess connection, PatVault pats,
            VaultProposalPublisher publisher, SecretScanner scanner, Clock clock, ReadDocument readDocument,
            ProposalRepository proposals) {
        return new PublishProposal(catalog, connection, pats, publisher, scanner, clock, readDocument, proposals);
    }
}
