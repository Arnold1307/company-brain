package dev.openbrain.drift;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import dev.openbrain.catalog.Catalog;
import dev.openbrain.catalog.CommitSha;
import dev.openbrain.catalog.AiSettings;
import dev.openbrain.catalog.AuthSettings;
import dev.openbrain.catalog.GitLabSettings;
import dev.openbrain.catalog.ProjectSource;
import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.catalog.SourceKind;
import dev.openbrain.catalog.SourceRef;
import dev.openbrain.catalog.VaultSettings;
import dev.openbrain.drift.adapter.out.FindingJdbcRepository;
import dev.openbrain.drift.application.CheckDocGap;
import dev.openbrain.drift.application.NewFinding;
import dev.openbrain.drift.domain.FindingType;
import dev.openbrain.ingestion.events.SnapshotActivated;
import dev.openbrain.ingestion.application.port.GitRepositoryReader;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class CheckDocGapTest {
    private static final SourceId ID = new SourceId(2);
    private static final CommitSha DEVELOP = new CommitSha("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa");
    private static final CommitSha LIVE = new CommitSha("bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb");
    private final GitRepositoryReader git = mock(GitRepositoryReader.class);
    private final FindingJdbcRepository findings = mock(FindingJdbcRepository.class);
    private ProjectSource project = new ProjectSource(
            new SourceRef(ID, SourceKind.PROJECT, "team/shop"), "Shop", "develop", "prod", "CHANGELOG.md",
            "README.md", List.of("docs"), List.of(), List.of());
    private Catalog catalog;

    @BeforeEach
    void setUp() {
        catalog = new Catalog(new SourceRef(new SourceId(1), SourceKind.VAULT, "team/vault"),
                new VaultSettings("main", List.of(), List.of(), "proposals"), List.of(project),
                new AiSettings("", "", "", "", 1, 1), new GitLabSettings("", "", ""), new AuthSettings(false));
        when(git.fetch(project, "prod")).thenReturn(Optional.of(LIVE));
    }

    @Test
    void codeDiffersDocsSameCreatesFinding() {
        when(git.changedPaths(project, LIVE, DEVELOP)).thenReturn(List.of("src/A.java"));

        checker().onSnapshot(new SnapshotActivated(ID, RefKind.DEVELOP, DEVELOP, Optional.of(LIVE), false));

        ArgumentCaptor<NewFinding> finding = ArgumentCaptor.forClass(NewFinding.class);
        verify(findings).upsertSystem(finding.capture());
        org.assertj.core.api.Assertions.assertThat(finding.getValue().type()).isEqualTo(FindingType.DOKU_NICHT_GEPFLEGT);
    }

    @Test
    void docChangeClearsFinding() {
        when(git.changedPaths(project, LIVE, DEVELOP)).thenReturn(List.of("src/A.java", "CHANGELOG.md"));

        checker().onSnapshot(new SnapshotActivated(ID, RefKind.DEVELOP, DEVELOP, Optional.of(LIVE), false));

        verify(findings).resolveDocGaps(ID, null);
    }

    @Test
    void noDiffNoFinding() {
        when(git.changedPaths(project, LIVE, DEVELOP)).thenReturn(List.of());

        checker().onSnapshot(new SnapshotActivated(ID, RefKind.DEVELOP, DEVELOP, Optional.of(LIVE), false));

        verify(findings).resolveDocGaps(ID, null);
    }

    @Test
    void ignoredPathsDoNotCount() {
        ProjectSource ignored = new ProjectSource(project.ref(), "Shop", "develop", "prod", "CHANGELOG.md",
                "README.md", List.of("docs"), List.of(), List.of("**/test/**"));
        catalog = new Catalog(new SourceRef(new SourceId(1), SourceKind.VAULT, "team/vault"),
                new VaultSettings("main", List.of(), List.of(), "proposals"), List.of(ignored),
                new AiSettings("", "", "", "", 1, 1), new GitLabSettings("", "", ""), new AuthSettings(false));
        when(git.fetch(ignored, "prod")).thenReturn(Optional.of(LIVE));
        when(git.changedPaths(ignored, LIVE, DEVELOP)).thenReturn(List.of("x/test/A.java"));

        checker().onSnapshot(new SnapshotActivated(ID, RefKind.DEVELOP, DEVELOP, Optional.of(LIVE), false));

        verify(findings).resolveDocGaps(ID, null);
    }

    @Test
    void ignoredDirectoryGlobMatchesTopLevelDirectory() {
        useProject(new ProjectSource(project.ref(), "Shop", "develop", "prod", "CHANGELOG.md",
                "README.md", List.of("docs"), List.of(), List.of("**/test/**")));
        when(git.changedPaths(project, LIVE, DEVELOP)).thenReturn(List.of("test/A.java"));

        checker().onSnapshot(new SnapshotActivated(ID, RefKind.DEVELOP, DEVELOP, Optional.of(LIVE), false));

        verify(findings).resolveDocGaps(ID, null);
        verify(findings, never()).upsertSystem(any());
    }

    @Test
    void docsGlobCountsAsDocumentation() {
        useProject(new ProjectSource(project.ref(), "Shop", "develop", "prod", "CHANGELOG.md",
                "README.md", List.of("docs/**/*.md"), List.of(), List.of()));
        when(git.changedPaths(project, LIVE, DEVELOP)).thenReturn(List.of("src/A.java", "docs/api/Usage.md"));

        checker().onSnapshot(new SnapshotActivated(ID, RefKind.DEVELOP, DEVELOP, Optional.of(LIVE), false));

        verify(findings).resolveDocGaps(ID, null);
        verify(findings, never()).upsertSystem(any());
    }

    @Test
    void atMostOnePerProject() {
        when(git.changedPaths(project, LIVE, DEVELOP)).thenReturn(List.of("src/A.java", "src/B.java"));

        checker().onSnapshot(new SnapshotActivated(ID, RefKind.DEVELOP, DEVELOP, Optional.of(LIVE), false));

        ArgumentCaptor<NewFinding> finding = ArgumentCaptor.forClass(NewFinding.class);
        verify(findings).upsertSystem(finding.capture());
        org.assertj.core.api.Assertions.assertThat(finding.getValue().sources()).containsExactly(ID);
    }

    @Test
    void liveMoveRechecksAndReopensMatchingGap() {
        when(git.fetch(project, "develop")).thenReturn(Optional.of(DEVELOP));
        when(git.changedPaths(project, LIVE, DEVELOP)).thenReturn(List.of("src/A.java"));

        checker().onSnapshot(new SnapshotActivated(ID, RefKind.LIVE, LIVE, Optional.empty(), false));

        org.mockito.ArgumentCaptor<NewFinding> finding = org.mockito.ArgumentCaptor.forClass(NewFinding.class);
        verify(findings).upsertSystem(finding.capture());
        verify(findings).reopenDocGap(ID, finding.getValue().fingerprint().value());
    }

    private void useProject(ProjectSource replacement) {
        project = replacement;
        catalog = new Catalog(new SourceRef(new SourceId(1), SourceKind.VAULT, "team/vault"),
                new VaultSettings("main", List.of(), List.of(), "proposals"), List.of(replacement),
                new AiSettings("", "", "", "", 1, 1), new GitLabSettings("", "", ""), new AuthSettings(false));
        when(git.fetch(replacement, "prod")).thenReturn(Optional.of(LIVE));
    }

    private CheckDocGap checker() {
        return new CheckDocGap(dev.openbrain.testsupport.CatalogHolders.fixed(catalog), git, findings);
    }
}
