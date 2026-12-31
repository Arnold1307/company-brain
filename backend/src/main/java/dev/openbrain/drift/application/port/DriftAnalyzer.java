package dev.openbrain.drift.application.port;

import dev.openbrain.drift.application.CandidateSet;
import dev.openbrain.drift.application.ChangeSubject;
import dev.openbrain.drift.domain.DriftVerdict;

public interface DriftAnalyzer {
    /** Compares a change with its candidates; the candidate set also bounds which searched areas may be claimed. */
    DriftVerdict compare(ChangeSubject change, CandidateSet candidates);
}
