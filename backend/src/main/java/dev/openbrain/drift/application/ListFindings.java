package dev.openbrain.drift.application;

import dev.openbrain.drift.adapter.out.FindingJdbcRepository;
import dev.openbrain.identity.AccessScope;
import java.util.LinkedHashMap;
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

    /** Counts readable findings without exposing domain types to consumer modules. */
    public Map<String, Long> countByType(AccessScope scope, FindingFilter filter) {
        Map<String, Long> counts = new LinkedHashMap<>();
        for (FindingView finding : repository.list(scope, filter)) {
            counts.merge(finding.type().name(), 1L, Long::sum);
        }
        return Map.copyOf(counts);
    }

    /** Finds one readable finding without exposing its domain identifier type to consumer modules. */
    public Optional<FindingView> findById(AccessScope scope, long id) {
        return repository.list(scope, new FindingFilter(null, null, null)).stream()
                .filter(finding -> finding.id().value() == id)
                .findFirst();
    }
}
