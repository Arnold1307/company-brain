package dev.openbrain.drift.application;

import dev.openbrain.drift.adapter.out.FindingJdbcRepository;
import dev.openbrain.identity.AccessScope;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;

@Service
public class ListFindings {

    private final FindingJdbcRepository repository;

    public ListFindings(FindingJdbcRepository repository) {
        this.repository = repository;
    }

    public FindingPage list(AccessScope scope, FindingFilter filter) {
        return new FindingPage(repository.list(scope, filter));
    }

    /** Counts the open readable findings of a project per type, in the database and without the list's row limit. */
    public Map<String, Long> countOpenByType(AccessScope scope, String project) {
        return repository.countOpenByType(scope, project);
    }

    /** Finds one readable finding without exposing its domain identifier type to consumer modules. */
    public Optional<FindingView> findById(AccessScope scope, long id) {
        return repository.list(scope, new FindingFilter(null, null, null)).stream()
                .filter(finding -> finding.id().value() == id)
                .findFirst();
    }
}
