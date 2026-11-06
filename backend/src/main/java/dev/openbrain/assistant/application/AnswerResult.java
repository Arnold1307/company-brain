package dev.openbrain.assistant.application;

import dev.openbrain.assistant.domain.Citation;
import java.util.List;

public record AnswerResult(String text, List<Citation> citations) {
    public AnswerResult { citations = List.copyOf(citations); }
}
