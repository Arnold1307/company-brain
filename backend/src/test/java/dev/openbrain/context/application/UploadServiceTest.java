package dev.openbrain.context.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import dev.openbrain.context.application.port.PdfTextExtractor;
import dev.openbrain.context.application.port.UploadRepository;
import dev.openbrain.context.application.port.UploadRepository.UploadSearchHit;
import dev.openbrain.identity.UserId;
import dev.openbrain.platform.SecretScanner;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class UploadServiceTest {

    @Test
    void storePdfExtractsMasksSecretsAndIndexesChunks() {
        UploadRepository repo = mock(UploadRepository.class);
        PdfTextExtractor pdf = mock(PdfTextExtractor.class);
        UploadService service = new UploadService(repo, pdf, new SecretScanner());
        UserId owner = new UserId(5L);

        byte[] bytes = new byte[] {1, 2, 3, 4};
        when(pdf.extract(bytes)).thenReturn("Freigabe glpat-abcdefghijklmnopqrstuvwx im Handbuch");
        when(repo.insert(owner, "spec.pdf", "application/pdf", bytes, "Freigabe [REDACTED] im Handbuch"))
                .thenReturn(11L);

        long id = service.store(owner, "spec.pdf", "application/pdf", bytes);

        assertThat(id).isEqualTo(11L);
        verify(repo).replaceChunks(eq(11L), eq(owner), eq(List.of("Freigabe [REDACTED] im Handbuch")));
    }

    @Test
    void searchSkipsBlankQueriesAndDelegatesToRepository() {
        UploadRepository repo = mock(UploadRepository.class);
        UploadService service = new UploadService(repo, b -> "", new SecretScanner());
        UserId owner = new UserId(5L);

        assertThat(service.search(owner, "   ")).isEmpty();

        List<UploadSearchHit> expected = List.of(new UploadSearchHit(11L, "spec.pdf", "application/pdf", "Treffer", 0.5));
        when(repo.search(owner, "Handbuch", UploadService.DEFAULT_SEARCH_LIMIT)).thenReturn(expected);
        assertThat(service.search(owner, " Handbuch ")).isEqualTo(expected);
    }

    @Test
    void storeTextUploadHandlesUtf8() {
        UploadRepository repo = mock(UploadRepository.class);
        UploadService service = new UploadService(repo, b -> "", new SecretScanner());
        UserId owner = new UserId(5L);
        byte[] bytes = "Notizinhalt".getBytes(StandardCharsets.UTF_8);

        when(repo.insert(owner, "notiz.txt", "text/plain", bytes, "Notizinhalt")).thenReturn(12L);
        assertThat(service.store(owner, "notiz.txt", "text/plain", bytes)).isEqualTo(12L);
        verify(repo).replaceChunks(eq(12L), eq(owner), any());
    }
}
