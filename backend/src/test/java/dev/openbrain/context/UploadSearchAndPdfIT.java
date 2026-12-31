package dev.openbrain.context;

import static org.assertj.core.api.Assertions.assertThat;

import dev.openbrain.PostgresTestBase;
import dev.openbrain.context.application.ChatContext;
import dev.openbrain.context.application.UploadService;
import dev.openbrain.context.application.port.UploadRepository.UploadSearchHit;
import dev.openbrain.identity.UserId;
import java.io.ByteArrayOutputStream;
import java.util.List;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class UploadSearchAndPdfIT extends PostgresTestBase {

    @Autowired private UploadService uploads;
    @Autowired private ChatContext chatContext;
    @Autowired private JdbcTemplate jdbc;

    private UserId owner;
    private UserId other;

    @BeforeEach
    void setupUsers() {
        jdbc.update("delete from upload");
        owner = insertUser("pdf-owner-" + System.nanoTime() + "@example.test");
        other = insertUser("pdf-other-" + System.nanoTime() + "@example.test");
    }

    private UserId insertUser(String email) {
        Long id = jdbc.queryForObject("""
                insert into app_user(email, name, role, status, created_at, updated_at)
                values (?, ?, 'USER', 'ACTIVE', now(), now()) returning id
                """, Long.class, email, email.substring(0, email.indexOf('@')));
        return new UserId(java.util.Objects.requireNonNull(id));
    }

    @Test
    void uploadedPdfIsExtractedChunkedSearchableAndUsableInChatContext() throws Exception {
        byte[] pdf = createPdf("Betriebshandbuch Freigabekette Kubernetes Deployment");
        long id = uploads.store(owner, "handbuch.pdf", "application/pdf", pdf);

        var stored = uploads.get(id, owner).orElseThrow();
        assertThat(stored.chunkCount()).isEqualTo(1);
        assertThat(stored.textContent()).contains("Betriebshandbuch Freigabekette Kubernetes Deployment");
        assertThat(uploads.listOwn(owner)).singleElement()
                .satisfies(summary -> assertThat(summary.chunkCount()).isEqualTo(1));

        List<UploadSearchHit> ownerHits = uploads.search(owner, "Freigabekette");
        assertThat(ownerHits).singleElement().satisfies(hit -> {
            assertThat(hit.uploadId()).isEqualTo(id);
            assertThat(hit.filename()).isEqualTo("handbuch.pdf");
            assertThat(hit.snippet()).containsIgnoringCase("Freigabekette");
        });
        assertThat(uploads.search(other, "Freigabekette")).isEmpty();

        assertThat(chatContext.uploadText(id, owner))
                .isPresent()
                .get().asString().contains("handbuch.pdf").contains("Kubernetes Deployment");
        assertThat(chatContext.uploadText(id, other)).isEmpty();
    }

    private static byte[] createPdf(String text) throws Exception {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage();
            doc.addPage(page);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                cs.beginText();
                cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                cs.newLineAtOffset(50, 700);
                cs.showText(text);
                cs.endText();
            }
            doc.save(out);
            return out.toByteArray();
        }
    }
}
