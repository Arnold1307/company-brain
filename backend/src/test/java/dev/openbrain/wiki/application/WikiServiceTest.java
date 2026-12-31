package dev.openbrain.wiki.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import dev.openbrain.wiki.application.WikiService.LocalPageWriteInput;
import dev.openbrain.wiki.application.port.WikiEventPort;
import dev.openbrain.wiki.application.port.WikiQueryPort;
import dev.openbrain.wiki.application.port.WikiQueryPort.SectionRow;
import dev.openbrain.wiki.application.port.WikiQueryPort.StoredLocalPage;
import dev.openbrain.wiki.domain.WikiRefRules.InvalidWikiRef;
import dev.openbrain.wiki.domain.WikiRefRules.SpecRef;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class WikiServiceTest {
    private static final String TOKEN = "service-secret";
    private static final String SHA_1 = "1111111111111111111111111111111111111111";
    private static final String SHA_2 = "2222222222222222222222222222222222222222";
    private static final SpecRef SPEC = new SpecRef("SPEC-GP-PASSWD", "1", "sha256:" + "a".repeat(64));

    @Test
    void rejectsMissingOrWrongServiceToken() {
        WikiQueryPort query = mock(WikiQueryPort.class);
        WikiEventPort events = mock(WikiEventPort.class);
        WikiService unconfigured = new WikiService(query);
        assertThatThrownBy(() -> unconfigured.verifyServiceToken(TOKEN))
                .isInstanceOfSatisfying(InvalidWikiRef.class, e -> assertThat(e.statusCode()).isEqualTo(401));

        WikiService service = new WikiService(query, events, TOKEN);
        assertThatThrownBy(() -> service.verifyServiceToken(null))
                .isInstanceOfSatisfying(InvalidWikiRef.class, e -> assertThat(e.statusCode()).isEqualTo(401));
        assertThatThrownBy(() -> service.verifyServiceToken("wrong"))
                .isInstanceOfSatisfying(InvalidWikiRef.class, e -> assertThat(e.statusCode()).isEqualTo(401));
        service.verifyServiceToken(TOKEN);
    }

    @Test
    void upsertsAndResolvesLocalPageAndEmitsWikiUpdatedEvent() {
        WikiQueryPort query = mock(WikiQueryPort.class);
        WikiEventPort events = mock(WikiEventPort.class);

        StoredLocalPage stored = new StoredLocalPage(
                7L,
                "demo/passwd",
                "wiki/passwd-reset.md",
                SHA_2,
                SHA_2,
                "Passwort zurücksetzen",
                Map.of(
                        "title", "Passwort zurücksetzen",
                        "spec_ref", Map.of("ref", SPEC.ref(), "version", SPEC.version(), "checksum", SPEC.checksum())),
                List.of(new SectionRow(List.of("Passwort zurücksetzen"), "passwort-zurücksetzen", "Reset Doku")));

        when(query.findPageUnscoped("demo/passwd", "wiki/passwd-reset.md", "passwd-reset.md", SHA_1))
                .thenReturn(Optional.empty());
        when(query.upsertLocalPage(any())).thenReturn(stored);

        WikiService service = new WikiService(query, events, TOKEN);
        var result = service.upsertLocalPage(
                TOKEN,
                new LocalPageWriteInput(
                        "demo/passwd",
                        "passwd-reset.md",
                        SHA_2,
                        "Passwort zurücksetzen",
                        "# Passwort zurücksetzen\n\nReset Doku",
                        SPEC,
                        SHA_1),
                "not-a-uuid",
                "e1f0a9b8c7d6e5f4a3b2c1d0e9f8a7b6",
                null);

        assertThat(result.projectId()).isEqualTo(7L);
        assertThat(result.changedSince()).isTrue();
        assertThat(result.eventDelivery()).isEqualTo("queued");
        verify(events).enqueueWikiUpdated(argThat(e -> "wiki.updated".equals(e.get("event_type"))));
        assertThat(result.receipt().status()).isEqualTo("accepted");
        assertThat(result.receipt().traceId()).isEqualTo("e1f0a9b8c7d6e5f4a3b2c1d0e9f8a7b6");

        when(query.findPageUnscoped("demo/passwd", "wiki/passwd-reset.md", "passwd-reset.md", SHA_2))
                .thenReturn(Optional.of(stored));
        var resolved = service.resolveLocalPage(
                TOKEN, "demo/passwd/wiki/passwd-reset.md@" + SHA_2, null, SHA_1);
        assertThat(resolved.changedSince()).isTrue();
        assertThat(resolved.spec_ref()).isEqualTo(SPEC);
        assertThat(resolved.markdown()).contains("spec_ref:");

        // Validation branches
        assertThatThrownBy(() -> service.upsertLocalPage(
                TOKEN,
                new LocalPageWriteInput("demo/passwd", "passwd-reset.md", SHA_2, " ", "body", SPEC, null),
                null,
                null,
                null))
                .isInstanceOf(InvalidWikiRef.class);
        assertThatThrownBy(() -> service.upsertLocalPage(
                TOKEN,
                new LocalPageWriteInput("demo/passwd", "passwd-reset.md", SHA_2, "Title", "body", null, null),
                null,
                null,
                null))
                .isInstanceOf(InvalidWikiRef.class);
        assertThatThrownBy(() -> service.resolveLocalPage(TOKEN, "", null, null))
                .isInstanceOf(InvalidWikiRef.class);
        assertThatThrownBy(() -> service.resolveLocalPage(TOKEN, "wiki/passwd-reset.md", null, null))
                .isInstanceOf(InvalidWikiRef.class);
    }
}
