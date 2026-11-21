package dev.openbrain.wiki.application.port;

import java.util.Map;

/**
 * Outbound port for emitting {@code wiki.updated} ({@code sdlc-event/v1}) after a local wiki page write.
 */
public interface WikiEventPort {
    /**
     * Publishes the given {@code sdlc-event/v1} envelope and returns the delivery status
     * ({@code "sent"}, {@code "skipped"}, or {@code "failed"}). Never throws on transport errors.
     */
    String publishWikiUpdated(Map<String, Object> eventEnvelope);
}
