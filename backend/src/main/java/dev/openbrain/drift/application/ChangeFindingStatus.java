package dev.openbrain.drift.application;

import dev.openbrain.drift.adapter.out.FindingJdbcRepository;
import dev.openbrain.drift.domain.FindingId;
import dev.openbrain.drift.domain.FindingStatus;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.identity.CurrentUser;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ChangeFindingStatus {

    public static final class FindingNotFound extends RuntimeException {}
    public static final class ReasonRequired extends IllegalArgumentException {}

    private final FindingJdbcRepository repository;

    public ChangeFindingStatus(FindingJdbcRepository repository) {
        this.repository = repository;
    }

    @Transactional
    public void change(FindingId id, AccessScope scope, CurrentUser actor, FindingStatus status, @Nullable String reason) {
        if (status == FindingStatus.AKZEPTIERT && (reason == null || reason.isBlank())) throw new ReasonRequired();
        if (!repository.changeStatus(id, scope, status, actor.id(), reason)) throw new FindingNotFound();
    }
}
