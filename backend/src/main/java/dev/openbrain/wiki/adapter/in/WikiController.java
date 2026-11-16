package dev.openbrain.wiki.adapter.in;

import dev.openbrain.identity.AccessScope;
import dev.openbrain.wiki.application.WikiService;
import dev.openbrain.wiki.domain.WikiRefRules.InvalidWikiRef;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * OpenWiki Hub contract endpoints ({@code /api/ref}, {@code /api/projects/{id}/ref},
 * {@code /api/projects/{id}/context}), gated by the caller's {@link AccessScope}.
 */
@RestController
@RequestMapping("/api")
class WikiController {
    private final WikiService wiki;

    WikiController(WikiService wiki) {
        this.wiki = wiki;
    }

    @GetMapping("/ref")
    WikiService.ResolvedWikiRef globalRef(
            AccessScope scope,
            @RequestParam(name = "ref", required = false) @Nullable String ref,
            @RequestParam(name = "project", required = false) @Nullable String project,
            @RequestParam(name = "since", required = false) @Nullable String since) {
        return wiki.resolveGlobal(scope, ref, project, since);
    }

    @GetMapping("/projects/{id}/ref")
    WikiService.ResolvedWikiRef projectRef(
            AccessScope scope,
            @PathVariable("id") long id,
            @RequestParam(name = "ref", required = false) @Nullable String ref,
            @RequestParam(name = "since", required = false) @Nullable String since) {
        return wiki.resolveByProjectId(scope, id, ref, since);
    }

    @GetMapping("/projects/{id}/context")
    ResponseEntity<byte[]> projectContext(
            AccessScope scope,
            @PathVariable("id") long id,
            @RequestParam(name = "sha", required = false) @Nullable String sha) {
        byte[] archive = wiki.buildContextArchive(scope, id, sha);
        String cleanSha = sha == null ? "" : sha.strip();
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("application/gzip"))
                .header("x-openwiki-sha", cleanSha)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"openwiki-" + cleanSha + ".tar.gz\"")
                .body(archive);
    }

    @ExceptionHandler(InvalidWikiRef.class)
    ResponseEntity<Map<String, String>> handleInvalid(InvalidWikiRef error) {
        return ResponseEntity.status(error.statusCode()).body(Map.of("error", error.getMessage()));
    }
}
