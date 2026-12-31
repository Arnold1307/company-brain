package dev.openbrain.changes.application;

import dev.openbrain.changes.ChangeId;
import dev.openbrain.changes.application.port.ChangeRepository;
import dev.openbrain.identity.AccessScope;
import java.util.Optional;
import org.springframework.stereotype.Service;

@Service
public final class ListChanges {

    private final ChangeRepository repository;

    public ListChanges(ChangeRepository repository) {
        this.repository = repository;
    }

    public ChangePage list(AccessScope scope, ChangeFilter filter) {
        return new ChangePage(repository.list(scope, filter));
    }

    public Optional<ChangeView> findReadableById(AccessScope scope, ChangeId id) {
        return repository.findReadableById(scope, id);
    }
}
