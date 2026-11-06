package dev.openbrain.drift.application;

import dev.openbrain.drift.adapter.out.FindingJdbcRepository;
import dev.openbrain.identity.AccessScope;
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
}
