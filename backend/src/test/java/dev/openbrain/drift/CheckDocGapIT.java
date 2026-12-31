package dev.openbrain.drift;

import static dev.openbrain.identity.AccessScopeTestSupport.scopeOf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import dev.openbrain.PostgresTestBase;
import dev.openbrain.catalog.Catalog;
import dev.openbrain.catalog.CatalogHolder;
import dev.openbrain.catalog.CommitSha;
import dev.openbrain.catalog.ProjectSource;
import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.drift.adapter.out.FindingJdbcRepository;
import dev.openbrain.drift.application.CheckDocGap;
import dev.openbrain.drift.domain.FindingId;
import dev.openbrain.drift.domain.FindingStatus;
import dev.openbrain.identity.UserId;
import dev.openbrain.ingestion.application.port.GitRepositoryReader;
import dev.openbrain.ingestion.events.SnapshotActivated;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/** The documentation-gap check against the real finding tables; only the git reader is a stand-in. */
class CheckDocGapIT extends PostgresTestBase {
    private static final CommitSha DEVELOP = new CommitSha("a".repeat(40));
    private static final CommitSha LIVE = new CommitSha("b".repeat(40));
    private static final CommitSha NEXT_LIVE = new CommitSha("c".repeat(40));
    private static final UserId USER = new UserId(1);

    @Autowired CatalogHolder catalogHolder;
    @Autowired FindingJdbcRepository findings;
    @Autowired JdbcTemplate jdbc;

    private final GitRepositoryReader git = mock(GitRepositoryReader.class);
    private ProjectSource project;
    private SourceId shop;

    @BeforeEach
    void setUp() {
        jdbc.update("delete from drift_finding");
        jdbc.update("""
                insert into app_user(id, email, name, role, status, created_at, updated_at)
                values (1, 'mara@example.test', 'Mara', 'USER', 'ACTIVE', now(), now())
                on conflict (id) do nothing
                """);
        Catalog catalog = catalogHolder.require();
        project = catalog.projects().stream().filter(p -> p.ref().project().equals("shop/backend")).findFirst()
                .orElseThrow();
        shop = project.ref().id();
    }

    @Test
    void docChangeClearsGap() {
        check(LIVE, "src/A.java");
        assertThat(open()).hasSize(1);

        check(LIVE, "src/A.java", project.changelog());

        assertThat(open()).isEmpty();
        assertThat(statuses()).containsExactly("BEHOBEN");
    }

    @Test
    void noDiffResolvesWithoutFingerprint() {
        check(LIVE, "src/A.java");

        check(LIVE);

        assertThat(open()).isEmpty();
    }

    @Test
    void atMostOneOpenGapPerProject() {
        check(LIVE, "src/A.java");
        check(LIVE, "src/A.java", "src/B.java");
        assertThat(open()).hasSize(1);

        check(NEXT_LIVE, "src/A.java");

        assertThat(open()).hasSize(1);
        assertThat(statuses()).containsExactlyInAnyOrder("OFFEN", "BEHOBEN");
    }

    @Test
    void acceptedGapHoldsUntilLiveMoves() {
        check(LIVE, "src/A.java");
        findings.changeStatus(only(), scopeOf(shop), FindingStatus.AKZEPTIERT, USER, "bewusst ohne Doku");

        check(LIVE, "src/A.java");
        assertThat(open()).isEmpty();

        check(NEXT_LIVE, "src/A.java");
        assertThat(open()).hasSize(1);
    }

    @Test
    void gapResolvedByUserStaysResolvedOnSameCommit() {
        check(LIVE, "src/A.java");
        findings.changeStatus(only(), scopeOf(shop), FindingStatus.BEHOBEN, USER, "erledigt");

        check(LIVE, "src/A.java");

        assertThat(open()).isEmpty();
        assertThat(statuses()).containsExactly("BEHOBEN");
    }

    @Test
    void gapResolvedBySystemReopensWhenCodeMovesAloneAgain() {
        check(LIVE, "src/A.java");
        check(LIVE, "src/A.java", project.changelog());
        assertThat(open()).isEmpty();

        check(LIVE, "src/A.java");

        assertThat(open()).hasSize(1);
    }

    private void check(CommitSha live, String... paths) {
        when(git.fetch(project, project.liveBranch())).thenReturn(Optional.of(live));
        when(git.changedPaths(project, live, DEVELOP)).thenReturn(List.of(paths));
        new CheckDocGap(catalogHolder, git, findings)
                .onSnapshot(new SnapshotActivated(shop, RefKind.DEVELOP, DEVELOP, Optional.empty(), false));
    }

    private List<Long> open() {
        return jdbc.queryForList("""
                select id from drift_finding
                where type = 'DOKU_NICHT_GEPFLEGT' and status = 'OFFEN' and source_ids = array[?]::bigint[]
                """, Long.class, shop.value()).stream().map(Objects::requireNonNull).toList();
    }

    private List<String> statuses() {
        return jdbc.queryForList("select status from drift_finding where type = 'DOKU_NICHT_GEPFLEGT'", String.class)
                .stream().map(Objects::requireNonNull).toList();
    }

    private FindingId only() {
        return new FindingId(Objects.requireNonNull(
                jdbc.queryForObject("select id from drift_finding where type = 'DOKU_NICHT_GEPFLEGT'", Long.class)));
    }
}
