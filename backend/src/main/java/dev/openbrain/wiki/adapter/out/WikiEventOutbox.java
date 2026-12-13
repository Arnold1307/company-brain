package dev.openbrain.wiki.adapter.out;

import dev.openbrain.wiki.application.port.WikiEventPort;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * WS-25 T4: Transaktionale Outbox für {@code wiki.updated} (sdlc-event/v1) an company-mcp.
 *
 * <p>{@link #enqueueWikiUpdated} schreibt den Eintrag in die Transaktion des Wiki-Schreibvorgangs
 * ({@code WikiService.upsertLocalPage}). Scheitert der Schreibvorgang, gibt es kein Ereignis. Das Relay
 * sendet danach. Die event_id steht beim Einreihen fest und geht bei jedem Versuch unverändert mit.
 * Ohne Konfiguration bleiben Einträge PENDING: sichtbar und nicht verloren.
 *
 * <p>Zustände: PENDING → SENDING (Lease) → DELIVERED. HTTP 4xx außer 429 → REJECTED. Wiederholbare
 * Fehler gehen zurück auf PENDING mit Backoff; nach {@link #MAX_ATTEMPTS} Versuchen → FAILED.
 */
@Component
class WikiEventOutbox implements WikiEventPort {

    static final int MAX_ATTEMPTS = 5;
    static final int BATCH_SIZE = 10;
    private static final int MAX_BACKOFF_SECONDS = 300;
    private static final Logger LOG = LoggerFactory.getLogger(WikiEventOutbox.class);

    private final JdbcClient db;
    private final JsonMapper json;
    private final TransactionTemplate transactions;
    private final WikiEventHttpAdapter http;
    private final AtomicLong undelivered = new AtomicLong();

    WikiEventOutbox(
            JdbcClient db,
            JsonMapper json,
            PlatformTransactionManager transactionManager,
            WikiEventHttpAdapter http) {
        this.db = db;
        this.json = json;
        this.transactions = new TransactionTemplate(transactionManager);
        this.http = http;
    }

    /** Reiht ein Ereignis ein. Teilt sich die Transaktion des Aufrufers. */
    @Override
    @Transactional
    public void enqueueWikiUpdated(Map<String, Object> eventEnvelope) {
        UUID eventId = UUID.fromString(Objects.requireNonNull((String) eventEnvelope.get("event_id")));
        String body = json.writeValueAsString(eventEnvelope);
        db.sql("INSERT INTO wiki_event_outbox(event_id,event_type,body,status,next_attempt_at) "
                        + "VALUES(:id,:type,CAST(:body AS jsonb),'PENDING',now())")
                .param("id", eventId)
                .param("type", "wiki.updated")
                .param("body", body)
                .update();
    }

    @Scheduled(fixedDelayString = "${open-brain.events.poll-interval:PT5S}")
    public void relay() {
        relayBatch();
    }

    /** Verarbeitet einen Stapel fälliger Einträge. Gibt die Anzahl der beanspruchten Einträge zurück. */
    int relayBatch() {
        if (!http.configured()) {
            return 0;
        }
        List<Row> batch = claimBatch();
        for (Row row : batch) {
            deliver(row);
        }
        return batch.size();
    }

    /** Anzahl der Einträge je Status. */
    Map<String, Long> countByStatus() {
        Map<String, Long> counts = new LinkedHashMap<>();
        db.sql("SELECT status, count(*) FROM wiki_event_outbox GROUP BY status ORDER BY status")
                .query((rs, n) -> Map.entry(rs.getString(1), rs.getLong(2)))
                .list()
                .forEach(e -> counts.put(e.getKey(), e.getValue()));
        return counts;
    }

    /** Einträge, die endgültig nicht zugestellt wurden (REJECTED oder FAILED) seit Prozessstart. */
    long undeliveredCount() {
        return undelivered.get();
    }

    boolean configured() {
        return http.configured();
    }

    String missingSettings() {
        return http.missingSettings();
    }

    private List<Row> claimBatch() {
        return transactions.execute(status -> db.sql(
                        "WITH picked AS (SELECT event_id FROM wiki_event_outbox WHERE "
                                + "(status='PENDING' AND next_attempt_at<=now()) "
                                + "OR (status='SENDING' AND updated_at<now()-interval '2 minutes') "
                                + "ORDER BY created_at FOR UPDATE SKIP LOCKED LIMIT " + BATCH_SIZE + ") "
                                + "UPDATE wiki_event_outbox o SET status='SENDING', attempts=attempts+1, updated_at=now() "
                                + "FROM picked WHERE o.event_id=picked.event_id "
                                + "RETURNING o.event_id, o.body::text AS body, o.attempts")
                .query((rs, n) -> new Row(
                        rs.getObject("event_id", UUID.class),
                        rs.getString("body"),
                        rs.getInt("attempts")))
                .list());
    }

    private void deliver(Row row) {
        try {
            int code = http.post(row.eventId(), row.body());
            if (code == 200 || code == 201) {
                db.sql("UPDATE wiki_event_outbox SET status='DELIVERED', last_error=NULL, updated_at=now() "
                                + "WHERE event_id=:id")
                        .param("id", row.eventId()).update();
            } else if (code >= 400 && code < 500 && code != 429) {
                reject(row, "HTTP " + code);
            } else {
                retry(row, "HTTP " + code);
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            retry(row, "InterruptedException");
        } catch (IOException ex) {
            retry(row, ex.getClass().getSimpleName());
        } catch (RuntimeException ex) {
            retry(row, ex.getClass().getSimpleName());
        }
    }

    private void reject(Row row, String error) {
        db.sql("UPDATE wiki_event_outbox SET status='REJECTED', last_error=:err, updated_at=now() WHERE event_id=:id")
                .param("err", truncate(error)).param("id", row.eventId()).update();
        undelivered.incrementAndGet();
        LOG.error("wiki.updated event {} rejected by company-mcp ({})", row.eventId(), error);
    }

    private void retry(Row row, String error) {
        if (row.attempts() >= MAX_ATTEMPTS) {
            db.sql("UPDATE wiki_event_outbox SET status='FAILED', last_error=:err, updated_at=now() WHERE event_id=:id")
                    .param("err", truncate(error)).param("id", row.eventId()).update();
            undelivered.incrementAndGet();
            LOG.error("wiki.updated event {} exhausted retries ({})", row.eventId(), error);
            return;
        }
        int delaySeconds = Math.min(MAX_BACKOFF_SECONDS, 1 << Math.min(row.attempts(), 8));
        db.sql("UPDATE wiki_event_outbox SET status='PENDING', next_attempt_at=now()+(:delay * interval '1 second'), "
                        + "last_error=:err, updated_at=now() WHERE event_id=:id")
                .param("delay", delaySeconds).param("err", truncate(error)).param("id", row.eventId()).update();
    }

    private static String truncate(String value) {
        return value.substring(0, Math.min(2000, value.length()));
    }

    record Row(UUID eventId, String body, int attempts) {}
}
