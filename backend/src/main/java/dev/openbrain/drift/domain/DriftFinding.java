package dev.openbrain.drift.domain;

import dev.openbrain.catalog.SourceId;
import dev.openbrain.identity.UserId;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/** Domain model for a finding and its auditable status transitions. */
public final class DriftFinding {

    public static class ReasonRequired extends IllegalArgumentException {
        public ReasonRequired() {
            super("A reason is required to accept a finding");
        }
    }

    public static class InvalidTransition extends IllegalStateException {
        public InvalidTransition(FindingStatus from, FindingStatus to) {
            super("Cannot transition finding from " + from + " to " + to);
        }
    }

    private final FindingType type;
    private final Set<SourceId> sources;
    private final String fingerprint;
    private final String origin;
    private final String stage;
    private final String text;
    private final List<Evidence> evidence;
    private final List<FindingStatusChange> history = new ArrayList<>();
    private FindingStatus status = FindingStatus.OFFEN;

    private DriftFinding(
            FindingType type,
            Set<SourceId> sources,
            String fingerprint,
            String origin,
            String stage,
            String text,
            List<Evidence> evidence) {
        if (sources.isEmpty()) throw new IllegalArgumentException("A finding must reference at least one source");
        this.type = type;
        this.sources = Set.copyOf(sources);
        this.fingerprint = fingerprint;
        this.origin = origin;
        this.stage = stage;
        this.text = text;
        this.evidence = List.copyOf(evidence);
    }

    public static DriftFinding open(
            FindingType type,
            Set<SourceId> sources,
            String fingerprint,
            String origin,
            String stage,
            String text,
            List<Evidence> evidence) {
        return new DriftFinding(type, sources, fingerprint, origin, stage, text, evidence);
    }

    public static DriftFinding reconstitute(
            FindingType type,
            Set<SourceId> sources,
            String origin,
            String stage,
            String text,
            List<Evidence> evidence,
            FindingStatus status) {
        DriftFinding finding = new DriftFinding(type, sources, "", origin, stage, text, evidence);
        finding.status = status;
        return finding;
    }

    public void startWork(UserId actor) {
        if (status == FindingStatus.AKZEPTIERT) {
            throw new InvalidTransition(status, FindingStatus.IN_BEARBEITUNG);
        }
        transition(FindingStatus.IN_BEARBEITUNG, actor, null);
    }

    public void accept(UserId actor, @Nullable String reason) {
        if (reason == null || reason.isBlank()) throw new ReasonRequired();
        transition(FindingStatus.AKZEPTIERT, actor, reason.trim());
    }

    public void notFoundAnymore() {
        if (status != FindingStatus.BEHOBEN && status != FindingStatus.AKZEPTIERT) {
            transition(FindingStatus.BEHOBEN, null, null);
        }
    }

    public void seenAgain() {
        if (status == FindingStatus.BEHOBEN) transition(FindingStatus.OFFEN, null, null);
    }

    public void resolve(UserId actor, @Nullable String reason) {
        if (status == FindingStatus.AKZEPTIERT) {
            throw new InvalidTransition(status, FindingStatus.BEHOBEN);
        }
        transition(FindingStatus.BEHOBEN, actor, reason != null ? reason.trim() : null);
    }

    public void reopen(UserId actor) {
        if (status == FindingStatus.AKZEPTIERT) {
            throw new InvalidTransition(status, FindingStatus.OFFEN);
        }
        transition(FindingStatus.OFFEN, actor, null);
    }

    public void changeStatus(FindingStatus target, UserId actor, @Nullable String reason) {
        if (status == target) {
            return;
        }
        switch (target) {
            case IN_BEARBEITUNG -> startWork(actor);
            case AKZEPTIERT -> accept(actor, reason);
            case BEHOBEN -> resolve(actor, reason);
            case OFFEN -> reopen(actor);
        }
    }

    private void transition(FindingStatus next, @Nullable UserId actor, @Nullable String reason) {
        if (status == next) return;
        FindingStatus previous = status;
        status = next;
        history.add(new FindingStatusChange(previous, next, actor, Instant.now(), reason));
    }

    public FindingType type() { return type; }
    public Set<SourceId> sources() { return sources; }
    public String fingerprint() { return fingerprint; }
    public String origin() { return origin; }
    public String stage() { return stage; }
    public String text() { return text; }
    public List<Evidence> evidence() { return evidence; }
    public FindingStatus status() { return status; }
    public List<FindingStatusChange> history() { return List.copyOf(history); }
}
