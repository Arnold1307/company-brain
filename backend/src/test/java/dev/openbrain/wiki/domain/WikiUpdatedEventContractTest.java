package dev.openbrain.wiki.domain;

import com.networknt.schema.Error;
import com.networknt.schema.InputFormat;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaLocation;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import dev.openbrain.wiki.domain.WikiRefRules.SpecRef;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * WS-25 T6 / AK-3: Der Sender company-brain erzeugt wiki.updated so, dass Umschlag und Payload
 * gegen die Vertragsschemas (Kopien aus sdlc-contracts v2.2.0, siehe src/test/resources/contracts)
 * gültig sind. Ein unbekanntes Payload-Feld wird abgelehnt, und die Meldung nennt das Feld.
 */
class WikiUpdatedEventContractTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final SchemaRegistry REGISTRY = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12);
    private static final String ENVELOPE_SCHEMA = "contracts/sdlc-event-v1.schema.json";
    private static final String PAYLOAD_SCHEMA = "contracts/payloads/wiki-updated.payload.schema.json";
    private static final String SHA256 = "sha256:" + "ab".repeat(32);

    @Test
    void wikiUpdatedEnvelopeAndPayloadMatchContract() {
        JsonNode envelope = envelope();

        assertThat(validate(ENVELOPE_SCHEMA, envelope)).as("Umschlag wiki.updated").isEmpty();
        assertThat(validate(PAYLOAD_SCHEMA, envelope.get("payload"))).as("Payload wiki.updated").isEmpty();
    }

    @Test
    void wikiUpdatedWithoutSpecRefStillMatchesContract() {
        // spec_ref ist im Umschlag und im Payload optional (Seite ohne gültigen Spec-Bezug).
        Map<String, Object> envelope = rawEnvelope();
        Map<String, Object> payload = payloadOf(envelope);
        payload.remove("spec_ref");
        envelope.remove("spec_ref");

        JsonNode node = JSON.valueToTree(envelope);
        assertThat(validate(ENVELOPE_SCHEMA, node)).as("Umschlag ohne spec_ref").isEmpty();
        assertThat(validate(PAYLOAD_SCHEMA, node.get("payload"))).as("Payload ohne spec_ref").isEmpty();
    }

    @Test
    void unknownPayloadFieldFailsAndNamesTheField() {
        Map<String, Object> envelope = rawEnvelope();
        Map<String, Object> payload = payloadOf(envelope);
        payload.put("unbekanntes_feld", "x");
        JsonNode payloadNode = JSON.valueToTree(payload);

        List<Error> errors = validate(PAYLOAD_SCHEMA, payloadNode);

        assertThat(errors).as("wiki.updated mit unbekanntem Feld").isNotEmpty();
        assertThat(errors).anyMatch(e -> e.getMessage().contains("unbekanntes_feld"));
    }

    private static JsonNode envelope() {
        return JSON.valueToTree(rawEnvelope());
    }

    private static Map<String, Object> payloadOf(Map<String, Object> envelope) {
        @SuppressWarnings("unchecked")
        Map<String, Object> payload = (Map<String, Object>) Objects.requireNonNull(envelope.get("payload"));
        return payload;
    }

    private static Map<String, Object> rawEnvelope() {
        return WikiRefRules.buildWikiUpdatedEvent(
                UUID.randomUUID().toString(),
                "4bf92f3577b34da6a3ce929d0e0e4736",
                Instant.parse("2026-12-13T10:00:00Z"),
                "projekt/wiki/seite.md",
                "3f9c2a1",
                new SpecRef("SPEC-GP-PASSWD", "3", SHA256));
    }

    private static List<Error> validate(String classpathSchema, JsonNode instance) {
        Schema schema = REGISTRY.getSchema(SchemaLocation.of("classpath:" + classpathSchema));
        schema.initializeValidators();
        return schema.validate(instance.toString(), InputFormat.JSON,
                ctx -> ctx.executionConfig(c -> c.formatAssertionsEnabled(true)));
    }
}
