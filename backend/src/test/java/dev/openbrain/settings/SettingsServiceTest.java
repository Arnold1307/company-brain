package dev.openbrain.settings;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import dev.openbrain.settings.application.SettingsService;
import dev.openbrain.settings.application.port.SettingsStore;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;

class SettingsServiceTest {

    private final FakeStore store = new FakeStore();
    private final List<Object> published = new ArrayList<>();
    private final ApplicationEventPublisher events = published::add;
    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();
    private Logger logger;

    @BeforeEach
    void attachLogAppender() {
        logger = (Logger) LoggerFactory.getLogger(SettingsService.class);
        appender.start();
        logger.addAppender(appender);
    }

    @AfterEach
    void detachLogAppender() {
        logger.detachAppender(appender);
        appender.stop();
    }

    private SettingsService service(Map<String, String> env) {
        return new SettingsService(store, () -> env, events);
    }

    @Test
    void envWinsOverDb() {
        store.upsert(Setting.AI_BASE_URL, "https://db.example");
        var s = service(Map.of("AI_BASE_URL", "https://env.example"));
        assertThat(s.value(Setting.AI_BASE_URL)).contains("https://env.example");
        assertThat(s.source(Setting.AI_BASE_URL)).contains(SettingSource.ENV);
    }

    @Test
    void blankEnvVariableDoesNotShadowDbOrDefault() {
        store.upsert(Setting.AI_BASE_URL, "https://db.example");
        var s = service(Map.of("AI_BASE_URL", "", "GITLAB_URL", "   "));
        assertThat(s.value(Setting.AI_BASE_URL)).contains("https://db.example");
        assertThat(s.source(Setting.AI_BASE_URL)).contains(SettingSource.DB);
        assertThat(s.value(Setting.GITLAB_URL)).contains("https://gitlab.com");
        assertThat(s.source(Setting.GITLAB_URL)).contains(SettingSource.DEFAULT);
    }

    @Test
    void legacyNameIsReadAndWarnedWithoutSecret() {
        var s = service(Map.of("OPEN_BRAIN_AI_KEY", "secret-key-k"));
        assertThat(s.value(Setting.AI_API_KEY)).contains("secret-key-k");
        assertThat(s.source(Setting.AI_API_KEY)).contains(SettingSource.ENV);
        // calling a second time should log the warning only once
        assertThat(s.value(Setting.AI_API_KEY)).contains("secret-key-k");

        List<String> logs = appender.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
        assertThat(logs)
                .hasSize(1)
                .anyMatch(l -> l.contains("OPEN_BRAIN_AI_KEY")
                        && l.contains("AI_API_KEY")
                        && !l.contains("secret-key-k"));
    }

    @Test
    void cannotOverwriteEnvValue() {
        var s = service(Map.of("GITLAB_URL", "https://g"));
        assertThatThrownBy(() -> s.save(Map.of(Setting.GITLAB_URL, "x")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(store.values).doesNotContainKey(Setting.GITLAB_URL);
    }

    @Test
    void missingForSetupListsRequiredWithoutValue() {
        assertThat(service(Map.of()).missingForSetup())
                .containsExactlyInAnyOrder(
                        Setting.GITLAB_PAT,
                        Setting.AI_BASE_URL,
                        Setting.AI_API_KEY,
                        Setting.AI_CHAT_MODEL,
                        Setting.AI_EMBEDDING_MODEL);
    }

    @Test
    void saveFiresChangedEvent() {
        var s = service(Map.of());
        s.save(Map.of(Setting.AI_CHAT_MODEL, "gpt-4o-mini"));
        assertThat(s.value(Setting.AI_CHAT_MODEL)).contains("gpt-4o-mini");
        assertThat(s.source(Setting.AI_CHAT_MODEL)).contains(SettingSource.DB);
        assertThat(published)
                .singleElement()
                .isInstanceOfSatisfying(
                        SettingsChanged.class,
                        ev -> assertThat(ev.changed()).containsExactly(Setting.AI_CHAT_MODEL));
    }

    private static final class FakeStore implements SettingsStore {
        private final Map<Setting, String> values = new EnumMap<>(Setting.class);

        @Override
        public Map<Setting, String> loadAll() {
            return Map.copyOf(values);
        }

        @Override
        public void upsert(Setting s, String plainValue) {
            values.put(s, plainValue);
        }
    }
}
