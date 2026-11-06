package dev.openbrain.changes.adapter.out;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import dev.openbrain.catalog.ProjectSource;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.catalog.SourceKind;
import dev.openbrain.catalog.SourceRef;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class GitLabMergeRequestReaderTest {
    private static final ProjectSource SHOP = new ProjectSource(new SourceRef(new SourceId(2), SourceKind.PROJECT,
            "shop/backend"), "Shop", "main", "prod", "CHANGELOG.md", "README.md", List.of(), List.of(), List.of());
    private @Nullable HttpServer server;

    @AfterEach void stopServer() {
        if (server != null) server.stop(0);
    }

    @Test
    void openMergeRequestToLiveBranchIsReported() throws Exception {
        assertThat(readerAnswering("[{\"iid\":3}]".getBytes(StandardCharsets.UTF_8)).hasOpen(SHOP)).isTrue();
    }

    @Test
    void oversizedAnswerIsNotRead() throws Exception {
        byte[] body = new byte[GitLabMergeRequestReader.MAX_BODY_BYTES + 10];
        Arrays.fill(body, (byte) ' ');
        body[0] = '[';
        body[1] = '1';
        body[body.length - 1] = ']';

        assertThat(readerAnswering(body).hasOpen(SHOP)).isFalse();
    }

    private GitLabMergeRequestReader readerAnswering(byte[] body) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v4/", exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            } catch (IOException ignored) {
                // the reader may stop reading an oversized answer early
            }
            exchange.close();
        });
        server.start();
        return new GitLabMergeRequestReader("http://127.0.0.1:" + server.getAddress().getPort(), "service-token",
                JsonMapper.builder().build());
    }
}
