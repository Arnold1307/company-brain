package dev.openbrain.assistant.adapter.out;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import dev.openbrain.assistant.application.port.WebSearch.WebResult;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class SearxngWebSearchTest {
    private HttpServer server;
    private String body = "{}";
    private int status = 200;

    @BeforeEach void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/search", exchange -> {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) { out.write(bytes); }
        });
        server.start();
    }

    @AfterEach void stop() { server.stop(0); }

    private String url() { return "http://127.0.0.1:" + server.getAddress().getPort(); }

    @Test void disabledWithoutUrlAndNeverCalls() {
        assertThat(new SearxngWebSearch("").search("frage")).isEmpty();
        assertThat(new SearxngWebSearch("   ").enabled()).isFalse();
    }

    @Test void parsesResultsAndDropsNonHttpUrlsAndCapsCount() {
        StringBuilder results = new StringBuilder();
        for (int i = 0; i < 8; i++) {
            results.append("{\"title\":\"T").append(i).append("\",\"url\":\"https://e.test/").append(i)
                    .append("\",\"content\":\"Text\"},");
        }
        body = "{\"results\":[{\"title\":\"bad\",\"url\":\"javascript:alert(1)\",\"content\":\"x\"}," + results
                .substring(0, results.length() - 1) + "]}";
        var found = new SearxngWebSearch(url()).search("frage");
        assertThat(found).hasSize(SearxngWebSearch.MAX_RESULTS);
        assertThat(found.get(0)).isEqualTo(new WebResult("T0", "https://e.test/0", "Text"));
    }

    @Test void snippetsAreCut() {
        body = "{\"results\":[{\"title\":\"A\",\"url\":\"https://e.test/a\",\"content\":\"" + "x".repeat(900) + "\"}]}";
        assertThat(new SearxngWebSearch(url()).search("frage").get(0).snippet())
                .hasSize(SearxngWebSearch.MAX_SNIPPET);
    }

    @Test void errorStatusAndBrokenJsonYieldNothing() {
        status = 500;
        assertThat(new SearxngWebSearch(url()).search("frage")).isEmpty();
        status = 200;
        body = "<html>nicht json";
        assertThat(new SearxngWebSearch(url()).search("frage")).isEmpty();
    }
}
