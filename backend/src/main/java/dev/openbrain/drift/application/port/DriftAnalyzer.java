package dev.openbrain.drift.application.port;

import dev.openbrain.drift.application.Candidate;
import dev.openbrain.drift.application.ChangeSubject;
import dev.openbrain.drift.domain.DriftVerdict;
import java.util.List;

public interface DriftAnalyzer {
    DriftVerdict compare(ChangeSubject change, List<Candidate> candidates);
}
