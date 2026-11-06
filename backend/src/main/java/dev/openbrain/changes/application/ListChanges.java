package dev.openbrain.changes.application;

import dev.openbrain.changes.adapter.out.ChangeJdbcRepository;
import dev.openbrain.changes.ChangeId;
import dev.openbrain.identity.AccessScope;
import java.util.Optional;
import org.springframework.stereotype.Service;

@Service
public final class ListChanges {

    private final ChangeJdbcRepository repository;

    public ListChanges(ChangeJdbcRepository repository) {
        this.repository = repository;
    }

    public ChangePage list(AccessScope scope, ChangeFilter filter) {
        return new ChangePage(repository.list(scope, filter));
    }

    public Optional<ChangeView> findReadableById(AccessScope scope, ChangeId id) {
        return repository.findReadableById(scope, id);
    }
}
