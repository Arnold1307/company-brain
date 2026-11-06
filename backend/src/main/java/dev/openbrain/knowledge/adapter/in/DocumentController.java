package dev.openbrain.knowledge.adapter.in;

import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.knowledge.DocumentType;
import dev.openbrain.knowledge.application.DocumentNotFound;
import dev.openbrain.knowledge.application.DocumentView;
import dev.openbrain.knowledge.application.GraphView;
import dev.openbrain.knowledge.application.NoteEntry;
import dev.openbrain.knowledge.application.ReadBacklinks;
import dev.openbrain.knowledge.application.ReadDocument;
import dev.openbrain.knowledge.application.ReadGraph;
import dev.openbrain.knowledge.application.ReadVaultTree;
import dev.openbrain.knowledge.application.VaultTree;
import dev.openbrain.knowledge.application.Freshness;
import dev.openbrain.platform.web.CorrelationFilter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Documents and vault navigation. A document of a source the person may not read answers 404 exactly like a missing
 * one, never 403, so the answer does not reveal that it exists.
 */
@RestController
@RequestMapping("/api")
class DocumentController {

    private final ReadDocument readDocument;
    private final ReadVaultTree readTree;
    private final ReadBacklinks readBacklinks;
    private final ReadGraph readGraph;

    DocumentController(
            ReadDocument readDocument, ReadVaultTree readTree, ReadBacklinks readBacklinks, ReadGraph readGraph) {
        this.readDocument = readDocument;
        this.readTree = readTree;
        this.readBacklinks = readBacklinks;
        this.readGraph = readGraph;
    }

    /**
     * {@code ref} is {@code live} or {@code develop} for projects, {@code main} for the vault. Without it the source
     * kind decides (vault MAIN, project LIVE), inside the scoped query.
     */
    @GetMapping("/documents")
    DocumentJson document(
            AccessScope scope,
            @RequestParam("source") long source,
            @RequestParam("path") String path,
            @RequestParam(name = "ref", required = false) @Nullable String ref) {
        return DocumentJson.of(readDocument.read(scope, new SourceId(source), path, ref(ref)));
    }

    @GetMapping("/vault/tree")
    VaultTree tree(AccessScope scope) {
        return readTree.read(scope);
    }

    @GetMapping("/vault/backlinks")
    BacklinksJson backlinks(AccessScope scope, @RequestParam("path") String path) {
        return new BacklinksJson(path, readBacklinks.read(scope, path));
    }

    @GetMapping("/vault/graph")
    GraphView graph(AccessScope scope) {
        return readGraph.read(scope);
    }

    /** One fixed answer for missing and for unreadable documents; it repeats nothing from the request. */
    @ExceptionHandler(DocumentNotFound.class)
    ProblemDetail notFound() {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, "No such document.");
        problem.setProperty("code", "DOCUMENT_NOT_FOUND");
        problem.setProperty(CorrelationFilter.MDC_KEY, MDC.get(CorrelationFilter.MDC_KEY));
        return problem;
    }

    private static @Nullable RefKind ref(@Nullable String ref) {
        if (ref == null || ref.isBlank()) {
            return null;
        }
        return switch (ref.trim().toLowerCase(Locale.ROOT)) {
            case "live" -> RefKind.LIVE;
            case "develop" -> RefKind.DEVELOP;
            case "main" -> RefKind.MAIN;
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "ref must be live, develop or main");
        };
    }

    record BacklinksJson(String path, List<NoteEntry> backlinks) {}

    record DocumentJson(
            long source,
            String path,
            RefKind ref,
            DocumentType type,
            String title,
            Map<String, Object> frontmatter,
            List<String> tags,
            List<DocumentView.Section> sections,
            List<DocumentView.Link> links,
            String commit,
            String lastCommit,
            String lastAuthor,
            Freshness freshness) {

        static DocumentJson of(DocumentView v) {
            return new DocumentJson(
                    v.source().value(), v.path(), v.ref(), v.type(), v.title(), v.frontmatter(), v.tags(), v.sections(),
                    v.links(), v.commit(), v.lastCommit(), v.lastAuthor(), v.freshness());
        }
    }
}
