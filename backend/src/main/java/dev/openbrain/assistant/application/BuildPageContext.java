package dev.openbrain.assistant.application;

import dev.openbrain.changes.application.ChangeFilter;
import dev.openbrain.changes.application.ListChanges;
import dev.openbrain.drift.application.ListFindings;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.knowledge.application.ReadDocument;
import java.util.StringJoiner;
import org.springframework.stereotype.Service;

/** Loads optional page context on the server through the same scoped read APIs as normal pages. */
@Service
public class BuildPageContext {
    private final ReadDocument documents;
    private final ListChanges changes;
    private final ListFindings findings;

    public BuildPageContext(ReadDocument documents, ListChanges changes, ListFindings findings) {
        this.documents = documents;
        this.changes = changes;
        this.findings = findings;
    }

    public String build(AccessScope scope, PageRef page) {
        try {
            return switch (page.kind()) {
                case DOCUMENT -> page.source() == null || page.path() == null ? "" : document(scope, page);
                case PROJECT -> page.source() == null ? "" : project(scope, page);
                case FINDING -> finding(scope, page);
                case CHANGES -> changeList(scope);
                case START, PROPOSAL -> "";
            };
        } catch (RuntimeException unavailableOrUnreadable) {
            // A page id is an untrusted hint. Missing and unreadable pages produce identical empty context.
            return "";
        }
    }

    private String document(AccessScope scope, PageRef page) {
        var source = page.source();
        var path = page.path();
        if (source == null || path == null) return "";
        var doc = documents.read(scope, source, path, null);
        StringJoiner text = new StringJoiner("\n");
        doc.sections().forEach(section -> text.add(section.text()));
        return "Dokument " + doc.path() + " (Commit " + doc.commit() + "):\n" + text;
    }

    private String project(AccessScope scope, PageRef page) {
        return document(scope, new PageRef(PageRef.PageKind.DOCUMENT, null, page.source(), "README.md"));
    }

    private String finding(AccessScope scope, PageRef page) {
        if (page.id() == null) return "";
        long id;
        try { id = Long.parseLong(page.id()); } catch (NumberFormatException invalid) { return ""; }
        return findings.findById(scope, id)
                .filter(item -> scope.canReadAll(item.sources()))
                .map(item -> "Befund: " + item.title() + "\n" + item.text() + "\nBelege: " + item.evidence())
                .orElse("");
    }

    private String changeList(AccessScope scope) {
        return changes.list(scope, new ChangeFilter(null, null, null, null, null)).items().stream()
                .limit(20)
                .map(item -> item.text() + " [" + item.path() + ", " + item.commit() + "]")
                .reduce((a, b) -> a + "\n" + b).orElse("");
    }
}
