package dev.openbrain.docgen;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.openbrain.catalog.CommitSha;
import dev.openbrain.catalog.ProjectSource;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.catalog.SourceKind;
import dev.openbrain.catalog.SourceRef;
import dev.openbrain.docgen.adapter.out.GitCodeReader;
import dev.openbrain.docgen.application.port.CodeReader;
import dev.openbrain.docgen.domain.DocGenException;
import dev.openbrain.ingestion.adapter.out.GitCliReader;
import dev.openbrain.platform.GitProcess;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GitCodeReaderTest {

    @TempDir
    Path temp;

    private Path bare;
    private Path work;
    private GitCodeReader codeReader;

    @BeforeEach
    void setUp() throws Exception {
        bare = temp.resolve("remote.git");
        work = temp.resolve("work");
        Files.createDirectories(bare);
        Files.createDirectories(work);
        git(bare, "init", "--bare", "-b", "main");
        git(bare, "--git-dir=" + bare, "config", "uploadpack.allowFilter", "true");
        git(bare, "--git-dir=" + bare, "config", "uploadpack.allowAnySHA1InWant", "true");
        git(work, "init", "-b", "main");
        git(work, "remote", "add", "origin", bare.toString());

        GitCliReader cli = new GitCliReader(temp.resolve("data"), new GitProcess(), ref -> bare.toUri().toString(), Optional.empty());
        codeReader = new GitCodeReader(cli);
    }

    @Test
    void throwsCodeDisabledWhenCodePathsEmpty() {
        ProjectSource disabled = project(List.of());
        assertThatThrownBy(() -> codeReader.read(disabled))
                .isInstanceOf(DocGenException.class)
                .extracting(e -> ((DocGenException) e).code())
                .isEqualTo(DocGenException.Code.DOCGEN_CODE_DISABLED);
    }

    @Test
    void readsOnlyMatchingCodePathsAndSkipsBinaryFiles() throws Exception {
        writeText("README.md", "# Readme");
        writeText("src/order/Order.java", "class Order {}");
        writeBytes("src/order/logo.png", new byte[] {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00});
        CommitSha c1 = commitAll("initial code");
        writeText("src/billing/Invoice.java", "class Invoice {}");
        CommitSha c2 = commitAll("add invoice");

        ProjectSource enabled = project(List.of("src/**"));
        CodeReader.CodeSnapshot snapshot = codeReader.read(enabled);

        assertThat(snapshot.commit()).isEqualTo(c2);
        assertThat(snapshot.files()).extracting(CodeReader.CodeFile::path)
                .containsExactly("src/billing/Invoice.java", "src/order/Order.java");
        assertThat(codeReader.commitSubjectsBetween(enabled, c1, c2, 50))
                .hasSize(1)
                .first()
                .asString()
                .endsWith("add invoice");
    }

    @Test
    void rejectsMoreThan400Files() throws Exception {
        for (int i = 0; i < 401; i++) {
            writeText("src/m/File" + i + ".java", "class File" + i + " {}");
        }
        commitAll("many files");

        assertThatThrownBy(() -> codeReader.read(project(List.of("src/**"))))
                .isInstanceOf(DocGenException.class)
                .extracting(e -> ((DocGenException) e).code())
                .isEqualTo(DocGenException.Code.DOCGEN_TOO_LARGE);
    }

    @Test
    void rejectsTotalCodeAbove2Mb() throws Exception {
        String big = "x".repeat(750_000);
        writeText("src/a.txt", big);
        writeText("src/b.txt", big);
        writeText("src/c.txt", big);
        commitAll("large files");

        assertThatThrownBy(() -> codeReader.read(project(List.of("src/**"))))
                .isInstanceOf(DocGenException.class)
                .extracting(e -> ((DocGenException) e).code())
                .isEqualTo(DocGenException.Code.DOCGEN_TOO_LARGE);
    }

    private ProjectSource project(List<String> codePaths) {
        return new ProjectSource(
                new SourceRef(new SourceId(7), SourceKind.PROJECT, "demo/shop"),
                "Shop",
                "main",
                "prod",
                "CHANGELOG.md",
                "README.md",
                List.of("docs/**/*.md"),
                List.of(),
                List.of(),
                List.of(),
                codePaths);
    }

    private void writeText(String rel, String content) throws IOException {
        Path file = work.resolve(rel);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content, StandardCharsets.UTF_8);
    }

    private void writeBytes(String rel, byte[] content) throws IOException {
        Path file = work.resolve(rel);
        Files.createDirectories(file.getParent());
        Files.write(file, content);
    }

    private CommitSha commitAll(String message) throws Exception {
        git(work, "add", "-A");
        git(work, "commit", "-m", message);
        git(work, "push", "origin", "main");
        return new CommitSha(git(work, "rev-parse", "HEAD").strip());
    }

    private static String git(Path dir, String... args) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>(List.of(
                "git", "-c", "user.name=Test", "-c", "user.email=test@example.test", "-c", "commit.gpgsign=false"));
        if (Files.isDirectory(dir.resolve("objects")) && Files.isRegularFile(dir.resolve("HEAD"))) {
            command.add("--git-dir=" + dir.toAbsolutePath());
        }
        command.addAll(List.of(args));
        Process p = new ProcessBuilder(command).directory(dir.toFile()).redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (p.waitFor() != 0) {
            throw new IllegalStateException(out);
        }
        return out;
    }
}
