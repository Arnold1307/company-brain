package dev.openbrain.drift.application;

import dev.openbrain.platform.StatusContributor;
import dev.openbrain.platform.StatusNote;
import java.util.List;
import org.springframework.stereotype.Component;

/** Shows on the status page that the daily drift-check limit is reached and checks continue tomorrow. */
@Component
public final class DriftStatusContributor implements StatusContributor {
    private final DailyDriftCheckBudget budget;

    public DriftStatusContributor(DailyDriftCheckBudget budget) { this.budget = budget; }

    @Override public List<StatusNote> notes() {
        return budget.exhaustedToday()
                ? List.of(new StatusNote(null, "Drift-Prüfung", "Tageslimit erreicht; Prüfungen werden morgen fortgesetzt"))
                : List.of();
    }
}
