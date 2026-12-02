package dev.openbrain.docgen.adapter.out;

import dev.openbrain.catalog.Catalog;
import dev.openbrain.catalog.CatalogHolder;
import dev.openbrain.catalog.CommitSha;
import dev.openbrain.catalog.RefKind;
import dev.openbrain.docgen.application.port.DocTarget;
import dev.openbrain.docgen.domain.DocFile;
import dev.openbrain.docgen.domain.DocGenException;
import dev.openbrain.docgen.domain.DocGrouping;
import dev.openbrain.docgen.domain.DocRun;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.identity.CurrentUser;
import dev.openbrain.knowledge.KnowledgeWriter;
import dev.openbrain.knowledge.application.DocumentNotFound;
import dev.openbrain.knowledge.application.DocumentView;
import dev.openbrain.knowledge.application.ReadDocument;
import dev.openbrain.proposals.ProposalCommit;
import dev.openbrain.proposals.application.PublishBatchProposal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

/**
 * Publishes generated documentation into the Obsidian Vault as a merge request. Existing notes without frontmatter
 * {@code generated: true} are never overwritten and fail closed as {@link Conflicts}.
 */
public final class VaultDocTarget implements DocTarget {

    private final CatalogHolder catalogHolder;
    private final ReadDocument readDocument;
    private final KnowledgeWriter knowledgeWriter;
    private final PublishBatchProposal publishBatch;

    public VaultDocTarget(
            CatalogHolder catalogHolder,
            ReadDocument readDocument,
            KnowledgeWriter knowledgeWriter,
            PublishBatchProposal publishBatch) {
        this.catalogHolder = catalogHolder;
        this.readDocument = readDocument;
        this.knowledgeWriter = knowledgeWriter;
        this.publishBatch = publishBatch;
    }

    @Override
    public String kind() {
        return "VAULT";
    }

    @Override
    public PublishOutcome publish(AccessScope scope, CurrentUser user, DocRun run, Map<String, String> options) {
        Catalog catalog = catalogHolder.require();
        String folder = DocGrouping.normalizeTargetFolder(run.targetFolder(), run.projectPath());

        List<String> conflicts = new ArrayList<>();
        List<ProposalCommit.FileChange> changes = new ArrayList<>(run.files().size());
        CommitSha discoveredBase = null;

        for (DocFile file : run.files()) {
            String targetPath = folder + file.path();
            try {
                DocumentView existing = readDocument.read(scope, catalog.vault().id(), targetPath, RefKind.MAIN);
                if (discoveredBase == null && !existing.commit().isBlank()) {
                    discoveredBase = new CommitSha(existing.commit());
                }
                if (!isGenerated(existing.frontmatter())) {
                    conflicts.add(targetPath);
                }
            } catch (DocumentNotFound missing) {
                // new target path in the Vault is safe to create
            }
            changes.add(new ProposalCommit.FileChange(targetPath, file.content()));
        }

        if (!conflicts.isEmpty()) {
            return new Conflicts(conflicts);
        }

        CommitSha baseCommit = resolveBaseCommit(options, catalog, discoveredBase);
        String shortSha = shortSha(run.commit());
        String title = "Doku aus " + run.projectPath() + (shortSha.isEmpty() ? "" : " @ " + shortSha);
        String branchSlug = "doku-" + DocGrouping.slug(run.projectPath()) + "-" + run.id().value();
        var receipt = publishBatch.publish(
                scope,
                user,
                new PublishBatchProposal.BatchRequest(
                        title,
                        "Automatisch erzeugte Dokumentation aus Lauf #" + run.id().value(),
                        branchSlug,
                        changes,
                        baseCommit,
                        "docgen/" + run.id().value()));
        return new MergeRequest(receipt.branch(), receipt.commit(), receipt.url());
    }

    private CommitSha resolveBaseCommit(
            Map<String, String> options, Catalog catalog, @Nullable CommitSha discoveredBase) {
        String optionBase = options.get("baseCommit");
        if (optionBase != null && !optionBase.isBlank()) {
            return new CommitSha(optionBase.strip());
        }
        Optional<CommitSha> active = knowledgeWriter.activeCommit(catalog.vault().id(), RefKind.MAIN);
        if (active.isPresent()) {
            return active.get();
        }
        if (discoveredBase != null) {
            return discoveredBase;
        }
        throw new DocGenException(
                DocGenException.Code.DOCGEN_NOT_READY,
                "Das Obsidian-Vault hat noch keinen synchronisierten Stand.");
    }

    private static boolean isGenerated(Map<String, Object> frontmatter) {
        Object flag = frontmatter.get("generated");
        if (flag instanceof Boolean b) {
            return b;
        }
        return flag != null && "true".equalsIgnoreCase(flag.toString().strip());
    }

    private static String shortSha(@Nullable CommitSha sha) {
        if (sha == null || sha.value().isBlank()) {
            return "";
        }
        return sha.value().substring(0, Math.min(7, sha.value().length()));
    }
}
