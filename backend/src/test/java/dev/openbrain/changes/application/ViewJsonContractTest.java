package dev.openbrain.changes.application;

import static org.assertj.core.api.Assertions.assertThat;

import dev.openbrain.catalog.SourceId;
import dev.openbrain.changes.ChangeId;
import dev.openbrain.changes.ChangeKind;
import dev.openbrain.changes.LiveStage;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class ViewJsonContractTest {
    private final JsonMapper mapper = JsonMapper.builder().build();

    @Test
    void projectViewSerialisesIdAsPlainNumber() {
        JsonNode json = mapper.valueToTree(new ProjectView(new SourceId(2), "Shop", "team/shop"));

        assertThat(json.get("id").isNumber()).isTrue();
        assertThat(json.get("id").asLong()).isEqualTo(2);
    }

    @Test
    void changeAndGoLiveViewsSerialiseIdsAsPlainNumbers() {
        ChangeView change = new ChangeView(new ChangeId(8), new SourceId(2), ChangeKind.CHANGELOG,
                Instant.parse("2026-11-01T00:00:00Z"), "a", "abc", "CHANGELOG.md", Optional.empty(), "API", LiveStage.NOT_LIVE, null);
        JsonNode json = mapper.valueToTree(new GoLiveView(new SourceId(2), "Shop", List.of(change), Map.of(), List.of(), true, 3));

        assertThat(json.get("source").isNumber()).isTrue();
        assertThat(json.get("notLive").get(0).get("id").isNumber()).isTrue();
        assertThat(json.get("notLive").get(0).get("source").asLong()).isEqualTo(2);
    }
}
