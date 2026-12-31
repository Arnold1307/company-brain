package dev.openbrain.assistant.application.port;

import java.util.List;

/** Web search for the chat when the person asks for it. Results are untrusted text and are never cited. */
public interface WebSearch {
    List<WebResult> search(String query);

    /** One result as the search engine returned it; all fields are untrusted. */
    record WebResult(String title, String url, String snippet) {}
}
