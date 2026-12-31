package dev.openbrain.assistant.application;

import java.util.List;

public record ModelAnswer(String text, List<String> citationIds) {
    public ModelAnswer { citationIds = List.copyOf(citationIds); }
}
