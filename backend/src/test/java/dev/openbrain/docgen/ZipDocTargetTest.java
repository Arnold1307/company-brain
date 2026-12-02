package dev.openbrain.docgen;

import static dev.openbrain.identity.AccessScopeTestSupport.scopeOfAs;
import static org.assertj.core.api.Assertions.assertThat;

import dev.openbrain.catalog.CommitSha;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.docgen.adapter.out.ZipDocTarget;
import dev.openbrain.docgen.application.port.DocTarget;
import dev.openbrain.docgen.domain.DocFile;
import dev.openbrain.docgen.domain.DocGrouping;
import dev.openbrain.docgen.domain.DocRun;
import dev.openbrain.docgen.domain.DocRunId;
import dev.openbrain.docgen.domain.DocRunStatus;
import dev.openbrain.docgen.domain.DocTemplate;
import dev.openbrain.identity.CurrentUser;
import dev.openbrain.identity.Role;
import dev.openbrain.identity.UserId;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.Test;

class ZipDocTargetTest {

    @Test
    void exportsAllGeneratedFilesAndReadme() throws Exception {
        ZipDocTarget zipTarget = new ZipDocTarget();
        DocRun run = new DocRun(
                new DocRunId(7),
                new SourceId(2),
                "demo/shop",
                DocTemplate.SPEC,
                "VAULT",
                "generiert/demo-shop/",
                new CommitSha("a".repeat(40)),
                null,
                DocRunStatus.DONE,
                null,
                1,
                1L,
                Instant.parse("2026-12-02T08:00:00Z"),
                Instant.parse("2026-12-02T08:01:00Z"),
                List.of(
                        new DocFile("spezifikation/index.md", "# Index", DocGrouping.sha256("# Index"), List.of()),
                        new DocFile("spezifikation/order.md", "# Order", DocGrouping.sha256("# Order"), List.of())));
        CurrentUser user = new CurrentUser(new UserId(1), "mara@firma.de", "Mara", Role.USER);
        DocTarget.PublishOutcome outcome = zipTarget.publish(scopeOfAs(user.id(), new SourceId(2)), user, run, Map.of());

        assertThat(outcome).isInstanceOf(DocTarget.Download.class);
        DocTarget.Download download = (DocTarget.Download) outcome;
        assertThat(download.filename()).isEqualTo("doku-demo-shop-7.zip");

        Map<String, String> entries = new LinkedHashMap<>();
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(download.bytes()), StandardCharsets.UTF_8)) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                entries.put(entry.getName(), new String(zis.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        assertThat(entries.keySet()).containsExactlyInAnyOrder(
                "spezifikation/index.md", "spezifikation/order.md", "README.md");
        assertThat(entries.get("README.md")).contains("demo/shop", "SPEC", "Maskierte Secrets: 1");
    }
}
