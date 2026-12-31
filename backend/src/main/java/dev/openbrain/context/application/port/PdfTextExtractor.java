package dev.openbrain.context.application.port;

/** Extracts plain UTF-8 text from an uploaded binary PDF document. */
public interface PdfTextExtractor {

    /** Returns extracted text (possibly empty when a PDF has no embedded text). */
    String extract(byte[] pdfBytes);
}
