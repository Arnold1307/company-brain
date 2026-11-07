package dev.openbrain.assistant.application;

import dev.openbrain.changes.application.ChangeFilter;
import dev.openbrain.changes.application.ChangeView;
import dev.openbrain.changes.application.ListChanges;
import dev.openbrain.drift.application.ListFindings;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.knowledge.application.ReadDocument;
import java.util.List;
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

    public PageContext build(AccessScope scope, PageRef page) {
        try {
            return switch (page.kind()) {
                case DOCUMENT -> page.source() == null || page.path() == null ? PageContext.NONE : document(scope, page);
                case PROJECT -> page.source() == null ? PageContext.NONE : project(scope, page);
                case FINDING -> finding(scope, page);
                case CHANGES -> changeList(scope);
                case START, PROPOSAL -> PageContext.NONE;
            };
        } catch (RuntimeException unavailableOrUnreadable) {
            // A page id is an untrusted hint. Missing and unreadable pages produce identical empty context.
            return PageContext.NONE;
        }
    }

    private PageContext document(AccessScope scope, PageRef page) {
        var source = page.source();
        var path = page.path();
        if (source == null || path == null) return PageContext.NONE;
        var doc = documents.read(scope, source, path, null);
        StringJoiner text = new StringJoiner("\n");
        doc.sections().forEach(section -> text.add(section.text()));
        return PageContext.of("Dokument " + doc.path() + " (Commit " + doc.commit() + "):\n" + text, List.of(source));
    }

    private PageContext project(AccessScope scope, PageRef page) {
        return document(scope, new PageRef(PageRef.PageKind.DOCUMENT, null, page.source(), "README.md"));
    }

    private PageContext finding(AccessScope scope, PageRef page) {
        if (page.id() == null) return PageContext.NONE;
        long id;
        try { id = Long.parseLong(page.id()); } catch (NumberFormatException invalid) { return PageContext.NONE; }
        return findings.findById(scope, id)
                .filter(item -> scope.canReadAll(item.sources()))
                .map(item -> PageContext.of("Befund: " + item.title() + "\n" + item.text() + "\nBelege: " + item.evidence(),
                        item.sources()))
                .orElse(PageContext.NONE);
    }

    private PageContext changeList(AccessScope scope) {
        List<ChangeView> items = changes.list(scope, new ChangeFilter(null, null, null, null, null)).items().stream()
                .limit(20).toList();
        String text = items.stream()
                .map(item -> item.text() + " [" + item.path() + ", " + item.commit() + "]")
                .reduce((a, b) -> a + "\n" + b).orElse("");
        return PageContext.of(text, items.stream().map(ChangeView::source).toList());
    }
}
