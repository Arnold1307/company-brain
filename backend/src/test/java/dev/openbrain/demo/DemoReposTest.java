package dev.openbrain.demo;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DemoReposTest {

    @Test
    void buildsDeterministicBareReposAndSecondEnsureKeepsIdenticalShas(@TempDir Path tempDir) throws Exception {
        DemoRepos repos = new DemoRepos(tempDir);
        repos.ensure();

        Path shopBare = repos.bareDir("demo/shop-backend");
        assertThat(shopBare).isDirectory();

        List<String> mainLog = gitLines(shopBare, "log", "--oneline", "main");
        assertThat(mainLog).hasSizeGreaterThanOrEqualTo(3);

        String mainSha = gitLine(shopBare, "rev-parse", "refs/heads/main");
        String prodSha = gitLine(shopBare, "rev-parse", "refs/heads/prod");
        assertThat(prodSha).isNotEqualTo(mainSha);

        String wissenSha = gitLine(repos.bareDir("demo/wissen"), "rev-parse", "refs/heads/main");
        String billingSha = gitLine(repos.bareDir("demo/billing"), "rev-parse", "refs/heads/main");

        // Second ensure() must be idempotent and keep identical SHAs
        repos.ensure();
        assertThat(gitLine(shopBare, "rev-parse", "refs/heads/main")).isEqualTo(mainSha);
        assertThat(gitLine(shopBare, "rev-parse", "refs/heads/prod")).isEqualTo(prodSha);
        assertThat(gitLine(repos.bareDir("demo/wissen"), "rev-parse", "refs/heads/main")).isEqualTo(wissenSha);
        assertThat(gitLine(repos.bareDir("demo/billing"), "rev-parse", "refs/heads/main")).isEqualTo(billingSha);
    }

    private static String gitLine(Path repoDir, String... args) throws Exception {
        return String.join("\n", gitLines(repoDir, args)).strip();
    }

    private static List<String> gitLines(Path repoDir, String... args) throws Exception {
        Path out = Files.createTempFile("test-git", ".out");
        try {
            var cmd = new java.util.ArrayList<String>();
            cmd.add("git");
            cmd.add("--git-dir=" + repoDir);
            cmd.addAll(List.of(args));
            Process p = new ProcessBuilder(cmd)
                    .directory(repoDir.toFile())
                    .redirectOutput(out.toFile())
                    .start();
            assertThat(p.waitFor()).isZero();
            return Files.readAllLines(out, StandardCharsets.UTF_8).stream()
                    .filter(s -> !s.isBlank())
                    .toList();
        } finally {
            Files.deleteIfExists(out);
        }
    }
}
