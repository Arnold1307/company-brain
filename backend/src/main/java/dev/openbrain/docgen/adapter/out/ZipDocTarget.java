package dev.openbrain.docgen.adapter.out;

import dev.openbrain.docgen.application.port.DocTarget;
import dev.openbrain.docgen.domain.DocFile;
import dev.openbrain.docgen.domain.DocGrouping;
import dev.openbrain.docgen.domain.DocRun;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.identity.CurrentUser;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Exports all generated files of a {@link DocRun} plus a metadata {@code README.md} as a ZIP archive. */
public final class ZipDocTarget implements DocTarget {

    @Override
    public String kind() {
        return "ZIP";
    }

    @Override
    public PublishOutcome publish(AccessScope scope, CurrentUser user, DocRun run, Map<String, String> options) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out, StandardCharsets.UTF_8)) {
            for (DocFile file : run.files()) {
                writeEntry(zip, file.path(), file.content());
            }
            writeEntry(zip, "README.md", readme(run));
        } catch (IOException e) {
            throw new UncheckedIOException("ZIP-Export fehlgeschlagen", e);
        }
        String slug = DocGrouping.slug(run.projectPath());
        String filename = "doku-" + (slug.isEmpty() ? "projekt" : slug) + "-" + run.id().value() + ".zip";
        return new Download(filename, out.toByteArray());
    }

    private static void writeEntry(ZipOutputStream zip, String path, String content) throws IOException {
        zip.putNextEntry(new ZipEntry(path));
        zip.write(content.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    private static String readme(DocRun run) {
        StringBuilder sb = new StringBuilder();
        sb.append("# Dokumentations-Export\n\n");
        sb.append("- Lauf-ID: ").append(run.id().value()).append('\n');
        sb.append("- Projekt: `").append(run.projectPath()).append("`\n");
        sb.append("- Vorlage: `").append(run.template().name()).append("`\n");
        sb.append("- Commit: `").append(run.commit() == null ? "-" : run.commit().value()).append("`\n");
        sb.append("- Erstellt: ").append(run.createdAt()).append('\n');
        sb.append("- Maskierte Secrets: ").append(run.maskedSecrets()).append("\n\n");
        sb.append("## Enthaltene Dateien\n\n");
        for (DocFile file : run.files()) {
            sb.append("- `").append(file.path()).append("`\n");
        }
        return sb.toString();
    }
}
