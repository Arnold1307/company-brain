package dev.openbrain.knowledge.application.port;

import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.knowledge.application.DocumentView;
import dev.openbrain.knowledge.application.NoteEntry;
import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

/**
 * Reads the active snapshots. Every method takes the reader's {@link AccessScope}; the implementation filters on its
 * readable sources inside the query, so content of other sources is never loaded.
 */
public interface KnowledgeStore {

    /** {@code ref} null means the default of the source kind: MAIN for the vault, LIVE for a project. */
    Optional<DocumentView> findDocument(AccessScope scope, SourceId source, String path, @Nullable RefKind ref);

    /** The notes of the readable vault, ordered by path. */
    List<NoteEntry> vaultNotes(AccessScope scope);

    /** Notes of the readable vault that link to the note; empty when the note itself is missing or not readable. */
    Optional<List<NoteEntry>> backlinks(AccessScope scope, String path);

    /** Resolved wikilinks between notes of the readable vault. */
    List<NoteLink> vaultLinks(AccessScope scope);

    /** Readable projects named in the frontmatter field {@code projects} of notes of the readable vault. */
    List<ProjectMention> projectMentions(AccessScope scope);

    record NoteLink(String fromPath, String toPath) {}

    record ProjectMention(String notePath, String project, String displayName) {}
}
