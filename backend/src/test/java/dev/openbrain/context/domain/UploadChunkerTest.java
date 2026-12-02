package dev.openbrain.context.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;

class UploadChunkerTest {

    @Test
    void blankTextProducesNoChunksAndShortTextStaysSingle() {
        assertThat(UploadChunker.chunk(null)).isEmpty();
        assertThat(UploadChunker.chunk("   \r\n\t ")).isEmpty();
        assertThat(UploadChunker.chunk("Kurzer Text")).containsExactly("Kurzer Text");
    }

    @Test
    void longTextSplitsAlongBoundariesWithOverlap() {
        String text = "Erster Absatz über Architektur und Entscheidungen.\r\n"
                + "Zweiter Absatz über ADRs, Freigaben und Deployments.\r\n"
                + "Dritter Absatz über Prüfstand und Review-Gates.";
        List<String> chunks = UploadChunker.chunk(text, 70, 15);
        assertThat(chunks).hasSizeGreaterThan(2);
        assertThat(chunks).allSatisfy(chunk -> assertThat(chunk).isNotBlank().hasSizeLessThanOrEqualTo(70));
        assertThat(String.join(" ", chunks)).contains("Architektur", "Freigaben", "Review-Gates.");
    }

    @Test
    void validatesBounds() {
        assertThatThrownBy(() -> UploadChunker.chunk("abc", 0, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> UploadChunker.chunk("abc", 10, 10)).isInstanceOf(IllegalArgumentException.class);
    }
}
