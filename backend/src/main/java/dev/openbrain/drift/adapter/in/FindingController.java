package dev.openbrain.drift.adapter.in;

import dev.openbrain.drift.application.ChangeFindingStatus;
import dev.openbrain.drift.application.FindingFilter;
import dev.openbrain.drift.application.FindingPage;
import dev.openbrain.drift.application.FindingView;
import dev.openbrain.drift.application.ListFindings;
import dev.openbrain.drift.domain.FindingId;
import dev.openbrain.drift.domain.FindingOrigin;
import dev.openbrain.drift.domain.FindingStatus;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.identity.CurrentUser;
import dev.openbrain.identity.GitLabUsernameLookup;
import java.util.Locale;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/findings")
class FindingController {

    record StatusRequest(@Nullable FindingStatus status, @Nullable String reason) {}

    private final ListFindings listFindings;
    private final ChangeFindingStatus changeStatus;
    private final GitLabUsernameLookup usernames;

    FindingController(ListFindings listFindings, ChangeFindingStatus changeStatus, GitLabUsernameLookup usernames) {
        this.listFindings = listFindings;
        this.changeStatus = changeStatus;
        this.usernames = usernames;
    }

    @GetMapping
    FindingPage list(
            AccessScope scope,
            @RequestParam(name = "status", required = false) @Nullable String status,
            @RequestParam(name = "project", required = false) @Nullable String project,
            @RequestParam(name = "origin", required = false) @Nullable String origin,
            @RequestParam(name = "owner", required = false) @Nullable String owner,
            @RequestParam(name = "path", required = false) @Nullable String path,
            CurrentUser user) {
        String resolvedOwner = owner == null || owner.isBlank() ? null
                : owner.equalsIgnoreCase("me") ? usernames.username(user.id()).orElse("") : owner.trim();
        return listFindings.list(scope,
                new FindingFilter(parse(status, FindingStatus.class), project, parse(origin, FindingOrigin.class), resolvedOwner, path));
    }

    @GetMapping("/{id}")
    FindingView get(@PathVariable long id, AccessScope scope) {
        return listFindings.findById(scope, id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    @PatchMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void change(
            @PathVariable long id,
            AccessScope scope,
            CurrentUser currentUser,
            @RequestBody(required = false) @Nullable StatusRequest request) {
        if (request == null || request.status() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Status ist erforderlich");
        }
        try {
            changeStatus.change(new FindingId(id), scope, currentUser, request.status(), request.reason());
        } catch (ChangeFindingStatus.FindingNotFound e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        } catch (dev.openbrain.drift.domain.DriftFinding.ReasonRequired e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Grund ist erforderlich");
        } catch (dev.openbrain.drift.domain.DriftFinding.InvalidTransition | IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }

    private static <T extends Enum<T>> @Nullable T parse(@Nullable String value, Class<T> type) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Enum.valueOf(type, value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ungültiger Parameterwert: " + value);
        }
    }
}
