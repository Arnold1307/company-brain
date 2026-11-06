package dev.openbrain.ingestion;

import static dev.openbrain.identity.AccessScopeTestSupport.scopeOf;
import static org.assertj.core.api.Assertions.assertThat;

import dev.openbrain.catalog.SourceId;
import dev.openbrain.drift.application.FindingFilter;
import dev.openbrain.drift.application.ListFindings;
import dev.openbrain.drift.application.NewFinding;
import dev.openbrain.drift.application.UpsertFinding;
import dev.openbrain.drift.domain.Evidence;
import dev.openbrain.drift.domain.FindingOrigin;
import dev.openbrain.drift.domain.FindingType;
import dev.openbrain.drift.domain.Fingerprint;
import dev.openbrain.identity.CurrentUser;
import dev.openbrain.identity.Role;
import dev.openbrain.identity.UserId;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class ResolveOwnersIT extends SyncTestBase {
    private static final CurrentUser USER = new CurrentUser(new UserId(1), "mara@example.test", "Mara", Role.USER);

    @Autowired UpsertFinding upsert;
    @Autowired ListFindings findings;

    @BeforeEach
    void prepareOwnerFilter() {
        jdbc.update("delete from drift_finding");
        jdbc.update("""
                insert into app_user(id, email, name, role, status, created_at, updated_at)
                values (1, 'mara@example.test', 'Mara', 'USER', 'ACTIVE', now(), now())
                on conflict (id) do nothing
                """);
    }

    @Test
    void ownerFilterOnlyNarrowsTheExistingAccessScope() {
        var id = upsert.upsert(new NewFinding(FindingType.WIDERSPRUCH, Set.of(shop, vault),
                new Fingerprint("owners-cross-source"), FindingOrigin.NEU, "Konflikt", "Beschreibung",
                List.<Evidence>of(), null), USER);
        jdbc.update("insert into finding_owner(finding_id, owner) values (?, ?)", id.value(), "mweber");

        FindingFilter mine = new FindingFilter(null, null, null, "mweber");
        assertThat(findings.list(scopeOf(shop), mine).items()).isEmpty();
        assertThat(findings.list(scopeOf(shop, vault), mine).items()).singleElement()
                .satisfies(view -> assertThat(view.owners()).containsExactly("mweber"));
    }
}
