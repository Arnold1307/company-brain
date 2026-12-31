package dev.openbrain.context.adapter.out;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.openbrain.context.domain.UploadRules.InvalidUpload;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;

class PdfBoxTextExtractorTest {

    private final PdfBoxTextExtractor extractor = new PdfBoxTextExtractor();

    @Test
    void extractsTextFromRealPdf() throws Exception {
        byte[] pdf = singlePagePdf("Architekturhandbuch Kapitel 1");
        assertThat(extractor.extract(pdf)).contains("Architekturhandbuch Kapitel 1");
    }

    @Test
    void rejectsEmptyOrCorruptPdf() {
        assertThatThrownBy(() -> extractor.extract(new byte[0])).isInstanceOf(InvalidUpload.class);
        assertThatThrownBy(() -> extractor.extract("not a pdf".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(InvalidUpload.class);
    }

    static byte[] singlePagePdf(String line) throws Exception {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage();
            doc.addPage(page);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                cs.beginText();
                cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                cs.newLineAtOffset(50, 700);
                cs.showText(line);
                cs.endText();
            }
            doc.save(out);
            return out.toByteArray();
        }
    }
}
