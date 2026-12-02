package dev.openbrain.context.adapter.out;

import dev.openbrain.context.application.port.PdfTextExtractor;
import dev.openbrain.context.domain.UploadRules.InvalidUpload;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.stereotype.Component;

/** Extracts bounded plain text from uploaded PDFs with Apache PDFBox. */
@Component
class PdfBoxTextExtractor implements PdfTextExtractor {
    static final int MAX_PAGES = 200;
    static final int MAX_EXTRACTED_CHARS = 500_000;

    @Override
    public String extract(byte[] pdfBytes) {
        if (pdfBytes == null || pdfBytes.length == 0) {
            throw new InvalidUpload("PDF-Datei ist leer.");
        }
        try (PDDocument doc = Loader.loadPDF(pdfBytes)) {
            if (doc.isEncrypted()) {
                throw new InvalidUpload("Verschlüsselte PDFs werden nicht unterstützt.");
            }
            if (doc.getNumberOfPages() > MAX_PAGES) {
                throw new InvalidUpload("PDF hat mehr als " + MAX_PAGES + " Seiten.");
            }
            PDFTextStripper stripper = new PDFTextStripper();
            String raw = stripper.getText(doc);
            if (raw == null) {
                return "";
            }
            String stripped = raw.strip();
            return stripped.length() <= MAX_EXTRACTED_CHARS
                    ? stripped
                    : stripped.substring(0, MAX_EXTRACTED_CHARS);
        } catch (InvalidUpload invalid) {
            throw invalid;
        } catch (Exception malformed) {
            throw new InvalidUpload("PDF konnte nicht gelesen werden.");
        }
    }
}
