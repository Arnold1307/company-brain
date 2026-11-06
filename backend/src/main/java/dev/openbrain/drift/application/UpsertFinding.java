package dev.openbrain.drift.application;

import dev.openbrain.drift.adapter.out.FindingJdbcRepository;
import dev.openbrain.drift.domain.FindingId;
import dev.openbrain.identity.CurrentUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UpsertFinding {

    private final FindingJdbcRepository repository;

    public UpsertFinding(FindingJdbcRepository repository) {
        this.repository = repository;
    }

    @Transactional
    public FindingId upsert(NewFinding finding, CurrentUser actor) {
        return repository.upsert(finding, actor.id());
    }

    @Transactional
    public FindingId upsertSystem(NewFinding finding) {
        return repository.upsertSystem(finding);
    }
}
