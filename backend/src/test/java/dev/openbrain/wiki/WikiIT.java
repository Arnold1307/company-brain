package dev.openbrain.wiki;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import dev.openbrain.PostgresTestBase;
import dev.openbrain.catalog.CommitSha;
import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.knowledge.DocumentInput;
import dev.openbrain.knowledge.DocumentType;
import dev.openbrain.knowledge.KnowledgeWriter;
import dev.openbrain.knowledge.SectionInput;
import dev.openbrain.knowledge.SnapshotId;
import dev.openbrain.wiki.application.WikiService;
import dev.openbrain.wiki.domain.WikiRefRules.InvalidWikiRef;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Contract tests for code-wiki contract ({@code /api/ref}, {@code /api/projects/{id}/ref},
 * {@code /api/projects/{id}/context}) gated by {@link AccessScope}.
 */
class WikiIT extends PostgresTestBase {
    @Autowired WikiService wiki;
    @Autowired KnowledgeWriter writer;
    @Autowired JdbcTemplate jdbc;

    private SourceId project;
    private AccessScope allowedScope;
    private AccessScope emptyScope;

    @BeforeEach void setUp() {
        jdbc.update("delete from chunk");
        jdbc.update("delete from document");
        jdbc.update("delete from source_snapshot");
        // Other ITs leave rows that reference source without ON DELETE CASCADE.
        jdbc.update("delete from chat_citation");
        jdbc.update("delete from chat_message_source");
        jdbc.update("delete from sync_status");
        jdbc.update("delete from source where kind = 'PROJECT'");
        Long id = jdbc.queryForObject("""
                insert into source (kind, gitlab_path, display_name, active, config)
                values ('PROJECT', 'sdlc/service', 'Service', true, '{}'::jsonb)
                returning id
                """, Long.class);
        project = new SourceId(Objects.requireNonNull(id));
        allowedScope = mock(AccessScope.class);
        when(allowedScope.readable()).thenReturn(Set.of(project));
        when(allowedScope.canRead(project)).thenReturn(true);
        emptyScope = mock(AccessScope.class);
        when(emptyScope.readable()).thenReturn(Set.of());
    }

    private static final String SHA_V1 = "1111111111111111111111111111111111111111";
    private static final String SHA_V2 = "2222222222222222222222222222222222222222";

    @Test void resolvesExactShaAnchorAndComputesChangedSinceWithinScope() {
        SnapshotId v1 = writer.beginSnapshot(project, RefKind.LIVE, new CommitSha(SHA_V1));
        writer.addDocument(v1, new DocumentInput(
                "wiki/quickstart.md",
                DocumentType.DOC,
                "Quickstart",
                Map.of(),
                List.of(),
                List.of(),
                List.of(
                        new SectionInput(List.of("Quickstart", "Retry handling"), "retry-handling",
                                "Retries use exponential backoff.", "h1", false),
                        new SectionInput(List.of("Quickstart", "Other"), "other",
                                "Some other content.", "h2", false)),
                new CommitSha(SHA_V1),
                Instant.now(),
                "Alice"));
        writer.activate(v1);

        var resV1 = wiki.resolveByProjectId(
                allowedScope, project.value(), "wiki/quickstart.md#retry-handling@" + SHA_V1, null);
        assertThat(resV1.content()).contains("exponential backoff");
        assertThat(resV1.sha()).isEqualTo(SHA_V1);
        assertThat(resV1.anchor()).isEqualTo("retry-handling");
        assertThat(resV1.changedSince()).isFalse();

        // Unreadable scope gets 404
        assertThatThrownBy(() -> wiki.resolveByProjectId(
                emptyScope, project.value(), "wiki/quickstart.md#retry-handling@" + SHA_V1, null))
                .isInstanceOfSatisfying(InvalidWikiRef.class, e -> assertThat(e.statusCode()).isEqualTo(404));

        // Activate v2 with updated retry-handling section
        SnapshotId v2 = writer.beginSnapshot(project, RefKind.DEVELOP, new CommitSha(SHA_V2));
        writer.addDocument(v2, new DocumentInput(
                "wiki/quickstart.md",
                DocumentType.DOC,
                "Quickstart",
                Map.of(),
                List.of(),
                List.of(),
                List.of(
                        new SectionInput(List.of("Quickstart", "Retry handling"), "retry-handling",
                                "Retries use linear backoff with jitter.", "h3", false),
                        new SectionInput(List.of("Quickstart", "Other"), "other",
                                "Some other content.", "h2", false)),
                new CommitSha(SHA_V2),
                Instant.now(),
                "Alice"));
        writer.activate(v2);

        var sinceRes = wiki.resolveGlobal(
                allowedScope, "sdlc/service/wiki/quickstart.md#retry-handling@" + SHA_V2, null, SHA_V1);
        assertThat(sinceRes.content()).contains("linear backoff with jitter");
        assertThat(sinceRes.changedSince()).isTrue();

        var unchangedRes = wiki.resolveGlobal(
                allowedScope, "sdlc/service/wiki/quickstart.md#other@" + SHA_V2, null, SHA_V1);
        assertThat(unchangedRes.changedSince()).isFalse();
    }

    @Test void buildsDeterministicContextArchiveAndRejectsUnknownShaOrScope() throws Exception {
        SnapshotId snap = writer.beginSnapshot(project, RefKind.LIVE, new CommitSha(SHA_V1));
        writer.addDocument(snap, new DocumentInput(
                "wiki/quickstart.md",
                DocumentType.DOC,
                "Quickstart",
                Map.of(),
                List.of(),
                List.of(),
                List.of(new SectionInput(List.of("Quickstart"), "quickstart", "Hello Wiki", "h1", false)),
                new CommitSha(SHA_V1),
                Instant.now(),
                "Alice"));
        writer.activate(snap);

        byte[] first = wiki.buildContextArchive(allowedScope, project.value(), SHA_V1);
        byte[] second = wiki.buildContextArchive(allowedScope, project.value(), SHA_V1);
        assertThat(sha256(first)).isEqualTo(sha256(second));

        assertThatThrownBy(() -> wiki.buildContextArchive(allowedScope, project.value(), "unknown"))
                .isInstanceOfSatisfying(InvalidWikiRef.class, e -> assertThat(e.statusCode()).isEqualTo(404));
        assertThatThrownBy(() -> wiki.buildContextArchive(emptyScope, project.value(), SHA_V1))
                .isInstanceOfSatisfying(InvalidWikiRef.class, e -> assertThat(e.statusCode()).isEqualTo(404));
    }

    private static String sha256(byte[] data) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
    }
}
