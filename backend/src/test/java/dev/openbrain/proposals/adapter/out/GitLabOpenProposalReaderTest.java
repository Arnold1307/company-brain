package dev.openbrain.proposals.adapter.out;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.sun.net.httpserver.HttpServer;
import dev.openbrain.catalog.Catalog;
import dev.openbrain.catalog.GitLabSettings;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.catalog.SourceKind;
import dev.openbrain.catalog.SourceRef;
import dev.openbrain.catalog.VaultSettings;
import dev.openbrain.proposals.application.port.OpenProposalsReader;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class GitLabOpenProposalReaderTest {
    private @Nullable HttpServer server;

    @AfterEach void stopServer() {
        if (server != null) server.stop(0);
    }

    @Test
    void readsOpenMergeRequestsOnlyFromConfiguredVaultWithUserPat() throws Exception {
        var requested = new java.util.concurrent.CopyOnWriteArrayList<String>();
        var token = new java.util.concurrent.atomic.AtomicReference<String>();
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/api/v4/", exchange -> {
            requested.add(exchange.getRequestURI().toString());
            token.set(exchange.getRequestHeaders().getFirst("PRIVATE-TOKEN"));
            byte[] body = "[{\"iid\":17,\"title\":\"Vault note\",\"web_url\":\"http://git.test/mr/17\",\"source_branch\":\"open-brain/alex/note\",\"created_at\":\"2026-11-01T12:00:00Z\"}]"
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();

        Catalog catalog = mock(Catalog.class);
        when(catalog.gitlab()).thenReturn(new GitLabSettings("http://127.0.0.1:" + server.getAddress().getPort(), "service-token", "hook"));
        when(catalog.vault()).thenReturn(new SourceRef(new SourceId(10), SourceKind.VAULT, "knowledge/company-vault"));
        when(catalog.vaultSettings()).thenReturn(new VaultSettings("main", List.of(), List.of(), "inbox/"));
        var reader = new GitLabOpenProposalReader(dev.openbrain.testsupport.CatalogHolders.fixed(catalog), JsonMapper.builder().build());

        var proposals = reader.list("user-read-api-pat");

        assertThat(requested).anySatisfy(uri -> assertThat(uri).contains("state=opened").contains("per_page=25"));
        assertThat(requested).allSatisfy(uri -> {
            assertThat(uri).contains("knowledge%2Fcompany-vault");
            assertThat(uri).doesNotContain("shop%2Fbackend");
        });
        assertThat(token.get()).isEqualTo("user-read-api-pat");
        assertThat(proposals.mergeRequests()).hasSize(1);
        assertThat(proposals.mergeRequests().getFirst().title()).isEqualTo("Vault note");
    }

    @Test
    void reportsNoVaultReadAccessWithoutReturningProjectProposals() throws Exception {
        var requested = new java.util.concurrent.atomic.AtomicReference<String>();
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/api/v4/", exchange -> {
            requested.set(exchange.getRequestURI().toString());
            exchange.sendResponseHeaders(403, -1);
            exchange.close();
        });
        server.start();
        Catalog catalog = mock(Catalog.class);
        when(catalog.gitlab()).thenReturn(new GitLabSettings("http://127.0.0.1:" + server.getAddress().getPort(), "service-token", "hook"));
        when(catalog.vault()).thenReturn(new SourceRef(new SourceId(10), SourceKind.VAULT, "knowledge/company-vault"));
        when(catalog.vaultSettings()).thenReturn(new VaultSettings("main", List.of(), List.of(), "inbox/"));
        var reader = new GitLabOpenProposalReader(dev.openbrain.testsupport.CatalogHolders.fixed(catalog), JsonMapper.builder().build());

        assertThatThrownBy(() -> reader.list("user-read-api-pat"))
                .isInstanceOf(OpenProposalsReader.NotReadable.class);
        assertThat(requested.get()).contains("knowledge%2Fcompany-vault").doesNotContain("shop%2Fbackend");
    }
}
