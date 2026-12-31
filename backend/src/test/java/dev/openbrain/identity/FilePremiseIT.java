package dev.openbrain.identity;

import static dev.openbrain.identity.AccessScopeTestSupport.scopeOf;
import static dev.openbrain.identity.AccessScopeTestSupport.scopeOfAs;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.lenient;

import dev.openbrain.catalog.CommitSha;
import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.ingestion.application.FilePremiseService;
import dev.openbrain.ingestion.application.port.GitRepositoryReader;
import dev.openbrain.ingestion.domain.FilePremisePath;
import dev.openbrain.ingestion.domain.FilePremiseState;
import dev.openbrain.identity.application.GitLabConnectionView;
import dev.openbrain.identity.application.ShowGitLabConnection;
import java.sql.Timestamp;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

class FilePremiseIT extends IdentityTestBase {
    private static final String COMMIT = "a".repeat(40);

    @MockitoBean GitRepositoryReader git;
    @MockitoBean AccessScopeResolver scopes;
    @MockitoBean ShowGitLabConnection gitlabConnection;
    @Autowired JdbcTemplate jdbc;
    @Autowired FilePremiseService premises;

    private UserId creator;
    private SourceId project;
    private AccessScope scope;

    @BeforeEach
    void setUpPremiseSource() {
        creator = createUser("premise@example.test", Role.USER, PW);
        Long id = jdbc.queryForObject("select id from source where gitlab_path = 'shop/backend'", Long.class);
        project = new SourceId(java.util.Objects.requireNonNull(id));
        scope = scopeOfAs(creator, project);
        lenient().when(scopes.resolve(creator)).thenReturn(scope);
        jdbc.update("delete from source_snapshot where source_id = ?", project.value());
        jdbc.update("delete from sync_status where source_id = ?", project.value());
        when(git.listPaths(any(), eq(new CommitSha(COMMIT)))).thenReturn(List.of("README.md"));
        createActiveSnapshot();
        markSuccessfulSync();
    }

    @Test
    void statesFollowSuccessfulSnapshotsAndDoNotTreatFailedSyncAsAbsence() {
        long id = premises.create(scope, creator, project.value(), RefKind.DEVELOP, "README.md");

        assertThat(premises.list(scope, creator)).singleElement().satisfies(premise -> {
            assertThat(premise.state()).isEqualTo(FilePremiseState.HOLDS);
            assertThat(premise.checkedCommit()).isEqualTo(COMMIT);
            assertThat(premise.lastPresentCommit()).isEqualTo(COMMIT);
            assertThat(premise.history()).extracting(change -> change.state())
                    .containsExactly(FilePremiseState.UNCHECKABLE, FilePremiseState.HOLDS);
        });

        jdbc.update("update sync_status set error = 'sync failed' where source_id = ? and ref = 'DEVELOP'", project.value());
        assertThat(premises.list(scope, creator)).singleElement().satisfies(premise -> {
            assertThat(premise.state()).isEqualTo(FilePremiseState.UNCHECKABLE);
            assertThat(premise.lastPresentCommit()).isEqualTo(COMMIT);
            assertThat(premise.reason()).isEqualTo("sync failed");
        });

        markSuccessfulSync();
        when(git.listPaths(any(), eq(new CommitSha(COMMIT)))).thenReturn(List.of());
        assertThat(premises.list(scope, creator)).singleElement()
                .satisfies(premise -> assertThat(premise.state()).isEqualTo(FilePremiseState.BROKEN));

        when(git.listPaths(any(), eq(new CommitSha(COMMIT)))).thenReturn(List.of("README.md"));
        assertThat(premises.list(scope, creator)).singleElement()
                .satisfies(premise -> assertThat(premise.state()).isEqualTo(FilePremiseState.HOLDS));

        assertThat(id).isPositive();
    }

    @Test
    void absentFileStartsDormantAndUnsharedSourcesStayHidden() {
        when(git.listPaths(any(), eq(new CommitSha(COMMIT)))).thenReturn(List.of());
        premises.create(scope, creator, project.value(), RefKind.DEVELOP, "docs/new.md");
        assertThat(premises.list(scope, creator)).singleElement()
                .satisfies(premise -> assertThat(premise.state()).isEqualTo(FilePremiseState.DORMANT));
        assertThat(premises.list(scopeOf(), creator)).isEmpty();
    }

    @Test
    void createRequiresSourceAccessAndSafeRelativePath() {
        assertThatThrownBy(() -> premises.create(scopeOf(), creator, project.value(), RefKind.DEVELOP, "README.md"))
                .isInstanceOf(FilePremiseService.PremiseNotFound.class);
        assertThatThrownBy(() -> FilePremisePath.requireValid("../README.md"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> FilePremisePath.requireValid("C:/README.md"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void onlyCreatorCanDeletePremise() {
        long id = premises.create(scope, creator, project.value(), RefKind.DEVELOP, "README.md");
        assertThat(premises.delete(id, scope, new UserId(creator.value() + 100))).isFalse();
        assertThat(premises.delete(id, scope, creator)).isTrue();
    }

    @Test
    void controllerExposesPremisesOnlyWithinResolvedAccessScope() {
        when(gitlabConnection.show(creator)).thenReturn(new GitLabConnectionView(
                GitLabConnectionView.State.CONNECTED, "mara", "Mara", List.of("read_api"), null, true, false, null));
        var browser = browser();
        assertThat(browser.signIn("premise@example.test", PW).status()).isEqualTo(200);
        var created = browser.post("/api/premises",
                "{\"source\":" + project.value() + ",\"ref\":\"DEVELOP\",\"path\":\"README.md\"}");
        assertThat(created.status()).isEqualTo(201);
        assertThat(browser.get("/api/premises").body()).contains("\"path\":\"README.md\"", "\"state\":\"HOLDS\"");

        when(scopes.resolve(creator)).thenReturn(scopeOfAs(creator));
        assertThat(browser.get("/api/premises").body()).doesNotContain("\"path\":\"README.md\"");
    }

    private void createActiveSnapshot() {
        jdbc.update("""
                insert into source_snapshot (source_id, ref, commit_sha, status, finished_at)
                values (?, 'DEVELOP', ?, 'ACTIVE', now())
                """, project.value(), COMMIT);
    }

    private void markSuccessfulSync() {
        Timestamp now = Timestamp.from(clock.instant());
        jdbc.update("""
                insert into sync_status (source_id, ref, last_attempt_at, last_success_at, error)
                values (?, 'DEVELOP', ?, ?, null)
                on conflict (source_id, ref) do update set
                    last_attempt_at = excluded.last_attempt_at,
                    last_success_at = excluded.last_success_at,
                    error = null
                """, project.value(), now, now);
    }
}
