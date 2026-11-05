package dev.openbrain.platform;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.spi.LoggingEvent;
import org.junit.jupiter.api.Test;

class LogSanitizerTest {

    @Test
    void sanitizerRemovesPatAndUrlCredentials() {
        String out = LogSanitizer.clean("clone https://oauth2:glpat-abc@git.example/x failed");
        assertThat(out).doesNotContain("glpat-abc").contains("git.example/x");
    }

    @Test
    void removesUrlPasswordOfAnyKind() {
        assertThat(LogSanitizer.clean("https://user:hunter2@host/p")).doesNotContain("hunter2");
    }

    @Test
    void removesBareTokenAndBearerHeader() {
        assertThat(LogSanitizer.clean("token glpat-abcdefghij1234567890 used")).doesNotContain("abcdefghij");
        assertThat(LogSanitizer.clean("Authorization: Bearer abcdef.ghijkl-1234567890")).doesNotContain("abcdef.ghijkl-1234567890");
    }

    @Test
    void leavesNormalTextAndNullAlone() {
        assertThat(LogSanitizer.clean("Synced 3 sources")).isEqualTo("Synced 3 sources");
        assertThat(LogSanitizer.clean("")).isEmpty();
    }

    @Test
    void logbackConverterCleansFormattedMessage() {
        var event = new LoggingEvent();
        event.setMessage("pull https://oauth2:glpat-abc@git.example/x");
        assertThat(new LogSanitizer.Converter().convert(event)).doesNotContain("glpat-abc");
    }
}
