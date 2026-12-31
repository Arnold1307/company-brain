package dev.openbrain.context.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class UploadRulesTest {

    @Test void directoryPartIsStrippedFromFileName() {
        assertThat(UploadRules.fileName("..\\..\\geheim/notiz.md")).isEqualTo("notiz.md");
        assertThat(UploadRules.fileName("C:\\Users\\x\\plan.txt")).isEqualTo("plan.txt");
    }

    @Test void dotNamesAreRefused() {
        assertThatThrownBy(() -> UploadRules.fileName("..")).isInstanceOf(UploadRules.InvalidUpload.class);
        assertThatThrownBy(() -> UploadRules.fileName("dir/")).isInstanceOf(UploadRules.InvalidUpload.class);
    }

    @Test void contentTypeIgnoresParametersAndRejectsUnknownTypes() {
        assertThat(UploadRules.contentType("Text/Plain; charset=utf-8")).isEqualTo("text/plain");
        assertThatThrownBy(() -> UploadRules.contentType("application/x-msdownload"))
                .isInstanceOf(UploadRules.InvalidUpload.class);
    }

    @Test void sizeLimitsAreEnforced() {
        assertThatThrownBy(() -> UploadRules.checkSize(0)).isInstanceOf(UploadRules.InvalidUpload.class);
        assertThatThrownBy(() -> UploadRules.checkSize(UploadRules.MAX_BYTES + 1))
                .isInstanceOf(UploadRules.InvalidUpload.class);
        UploadRules.checkSize(UploadRules.MAX_BYTES);
    }

    @Test void binaryBytesAreNotTextUtf8() {
        assertThatThrownBy(() -> UploadRules.utf8Text(new byte[] {(byte) 0xff, (byte) 0xfe, 0x00}))
                .isInstanceOf(UploadRules.InvalidUpload.class);
        assertThat(UploadRules.utf8Text("Grüße".getBytes(java.nio.charset.StandardCharsets.UTF_8))).isEqualTo("Grüße");
    }
}
