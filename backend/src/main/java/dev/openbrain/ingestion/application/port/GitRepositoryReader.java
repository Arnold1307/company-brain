package dev.openbrain.ingestion.application.port;

import dev.openbrain.catalog.CommitSha;
import dev.openbrain.catalog.ProjectSource;
import dev.openbrain.ingestion.FileCommit;
import dev.openbrain.ingestion.RepoFile;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Reads the documentation of a project from its GitLab repository. No source code is stored locally. */
public interface GitRepositoryReader {

    /** Fetches the branch and returns its head; empty if the branch does not exist. */
    Optional<CommitSha> fetch(ProjectSource source, String branch);

    /** True when the repository has at least one branch; false for a repository nobody has pushed to yet. */
    boolean hasBranches(ProjectSource source);

    /** The configured documentation files (readme, changelog, docs) at the commit. */
    List<RepoFile> readDocs(ProjectSource source, CommitSha commit);

    /** Commits of the fetched branch that touched the path, newest first, not older than {@code since}. */
    List<FileCommit> history(ProjectSource source, String branch, String path, Instant since);

    /** Reads one configured documentation file at an already fetched commit. */
    Optional<String> readFile(ProjectSource source, CommitSha commit, String path);

    /** Paths that differ between two fetched commits. */
    List<String> changedPaths(ProjectSource source, CommitSha a, CommitSha b);

    /** Number of commits on the fetched branch after {@code from}. */
    int commitsSince(ProjectSource source, String branch, CommitSha from);

    /** All paths present in the repository tree at the already fetched commit. */
    List<String> listPaths(ProjectSource source, CommitSha commit);

    /** Reads one UTF-8 text file at an already fetched commit; empty if absent or binary. */
    Optional<String> readTextFile(ProjectSource source, CommitSha commit, String path);

    /** Up to {@code limit} short commit subjects ({@code <hash> <subject>}) between {@code base} and {@code head}. */
    List<String> commitSubjectsBetween(
            ProjectSource source, CommitSha base, CommitSha head, List<String> pathSpecs, int limit);
}
