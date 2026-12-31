package dev.openbrain.wiki.application.port;

import java.util.Map;

/**
 * Reiht das {@code sdlc-event/v1}-Ereignis {@code wiki.updated} ein. Der Aufruf teilt sich die Transaktion
 * des Wiki-Schreibvorgangs: Scheitert der Schreibvorgang, gibt es kein Ereignis. Die Zustellung erfolgt
 * danach durch ein Relay; der Aufrufer wartet nicht auf company-mcp.
 */
public interface WikiEventPort {
    void enqueueWikiUpdated(Map<String, Object> eventEnvelope);
}
