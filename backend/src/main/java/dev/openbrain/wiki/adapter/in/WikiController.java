package dev.openbrain.wiki.adapter.in;

import dev.openbrain.identity.AccessScope;
import dev.openbrain.wiki.application.WikiService;
import dev.openbrain.wiki.application.WikiService.LocalPageResolvedView;
import dev.openbrain.wiki.application.WikiService.LocalPageUpsertResult;
import dev.openbrain.wiki.application.WikiService.LocalPageWriteInput;
import dev.openbrain.wiki.domain.WikiRefRules.InvalidWikiRef;
import dev.openbrain.wiki.domain.WikiRefRules.SpecRef;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Code-wiki contract endpoints ({@code /api/ref}, {@code /api/projects/{id}/ref},
 * {@code /api/projects/{id}/context}) gated by the caller's {@link AccessScope}, plus
 * service-token-authenticated local page endpoints ({@code POST/GET /api/local/pages}).
 */
@RestController
@RequestMapping("/api")
class WikiController {
    static final String SERVICE_TOKEN_HEADER = "X-Company-Brain-Token";
    static final String EVENT_ID_HEADER = "X-SDLC-Event-Id";
    static final String TRACE_ID_HEADER = "X-SDLC-Trace-Id";
    static final String TRACEPARENT_HEADER = "traceparent";

    private final WikiService wiki;

    WikiController(WikiService wiki) {
        this.wiki = wiki;
    }

    record SpecRefPayload(@Nullable String ref, @Nullable Object version, @Nullable String checksum) {
        SpecRef toDomain() {
            return new SpecRef(
                    ref == null ? "" : ref,
                    version == null ? "" : String.valueOf(version),
                    checksum == null ? "" : checksum);
        }
    }

    record LocalPageRequest(
            @Nullable String projectPath,
            @Nullable String page,
            @Nullable String sha,
            @Nullable String title,
            @Nullable String body,
            @Nullable SpecRefPayload spec_ref,
            @Nullable String changedSince) {}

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
                .header("x-wiki-sha", cleanSha)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"wiki-" + cleanSha + ".tar.gz\"")
                .body(archive);
    }

    @PostMapping("/local/pages")
    ResponseEntity<LocalPageUpsertResult> upsertLocalPage(
            @RequestHeader(name = SERVICE_TOKEN_HEADER, required = false) @Nullable String serviceToken,
            @RequestHeader(name = EVENT_ID_HEADER, required = false) @Nullable String eventId,
            @RequestHeader(name = TRACE_ID_HEADER, required = false) @Nullable String traceId,
            @RequestHeader(name = TRACEPARENT_HEADER, required = false) @Nullable String traceparent,
            @RequestBody(required = false) @Nullable LocalPageRequest body) {
        if (body == null) {
            throw new InvalidWikiRef("Request body is required.", 400);
        }
        LocalPageUpsertResult result = wiki.upsertLocalPage(
                serviceToken,
                new LocalPageWriteInput(
                        body.projectPath(),
                        body.page(),
                        body.sha(),
                        body.title(),
                        body.body(),
                        body.spec_ref() == null ? null : body.spec_ref().toDomain(),
                        body.changedSince()),
                eventId,
                traceId,
                traceparent);
        return ResponseEntity.status(HttpStatus.CREATED).body(result);
    }

    @GetMapping("/local/pages")
    LocalPageResolvedView resolveLocalPage(
            @RequestHeader(name = SERVICE_TOKEN_HEADER, required = false) @Nullable String serviceToken,
            @RequestParam(name = "ref", required = false) @Nullable String ref,
            @RequestParam(name = "project", required = false) @Nullable String project,
            @RequestParam(name = "since", required = false) @Nullable String since) {
        return wiki.resolveLocalPage(serviceToken, ref, project, since);
    }

    @ExceptionHandler(InvalidWikiRef.class)
    ResponseEntity<Map<String, String>> handleInvalid(InvalidWikiRef error) {
        return ResponseEntity.status(error.statusCode()).body(Map.of("error", error.getMessage()));
    }
}
