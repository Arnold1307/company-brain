package dev.openbrain.drift.application;

import dev.openbrain.drift.adapter.out.FindingJdbcRepository;
import dev.openbrain.drift.domain.FindingId;
import dev.openbrain.identity.CurrentUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UpsertFinding {

    private final FindingJdbcRepository repository;
    private final ResolveOwners owners;

    public UpsertFinding(FindingJdbcRepository repository, ResolveOwners owners) {
        this.repository = repository;
        this.owners = owners;
    }

    @Transactional
    public FindingId upsert(NewFinding finding, CurrentUser actor) {
        FindingId id = repository.upsert(finding, actor.id());
        repository.replaceOwners(id, owners.forSources(sourceFiles(finding)));
        return id;
    }

    @Transactional
    public FindingId upsertSystem(NewFinding finding) {
        FindingId id = repository.upsertSystem(finding);
        repository.replaceOwners(id, owners.forSources(sourceFiles(finding)));
        return id;
    }

    private static java.util.List<SourceFile> sourceFiles(NewFinding finding) {
        java.util.LinkedHashSet<SourceFile> files = new java.util.LinkedHashSet<>();
        java.util.Set<dev.openbrain.catalog.SourceId> evidenceSources = new java.util.HashSet<>();
        for (dev.openbrain.drift.domain.Evidence evidence : finding.evidence()) {
            if (evidence instanceof dev.openbrain.drift.domain.Quote quote) {
                evidenceSources.add(quote.source());
                files.add(new SourceFile(quote.source(), quote.path()));
            } else if (evidence instanceof dev.openbrain.drift.domain.SearchedArea area) {
                if (!area.paths().isEmpty()) evidenceSources.add(area.source());
                area.paths().forEach(path -> files.add(new SourceFile(area.source(), path)));
            }
        }
        finding.sources().stream().filter(source -> !evidenceSources.contains(source))
                .forEach(source -> files.add(new SourceFile(source, "")));
        return java.util.List.copyOf(files);
    }
}
