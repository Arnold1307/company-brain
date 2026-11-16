package dev.openbrain.context;

import static org.assertj.core.api.Assertions.assertThat;

import dev.openbrain.PostgresTestBase;
import dev.openbrain.context.application.ChatContext;
import dev.openbrain.context.application.CircleService;
import dev.openbrain.context.application.UploadService;
import dev.openbrain.identity.UserId;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class ChatContextIT extends PostgresTestBase {
    @Autowired ChatContext chatContext;
    @Autowired CircleService circles;
    @Autowired UploadService uploads;
    @Autowired JdbcTemplate jdbc;
    private UserId owner;
    private UserId other;

    @BeforeEach void setUp() {
        jdbc.update("delete from context_item");
        jdbc.update("delete from context_circle");
        jdbc.update("delete from upload");
        jdbc.update("delete from app_user");
        owner = user("owner@example.test");
        other = user("other@example.test");
    }

    @Test void circleTextContainsOnlyActiveItems() {
        long id = circles.create(owner, "Ton", "Kurz und sachlich", "private", List.of(
                new CircleService.ItemInput("prompt", "Stil", true, false, "{\"systemPrompt\":\"knapp\"}"),
                new CircleService.ItemInput("skill", "Alt", false, false, "{}")));
        String text = chatContext.circleText(id, owner).orElseThrow();
        assertThat(text).contains("Kontext-Zirkel: Ton", "Kurz und sachlich", "[prompt] Stil", "knapp");
        assertThat(text).doesNotContain("Alt");
    }

    @Test void foreignPrivateCircleYieldsNothing() {
        long id = circles.create(owner, "Privat", null, "private", List.of());
        assertThat(chatContext.circleText(id, other)).isEmpty();
    }

    @Test void textUploadIsIncludedWithFileName() {
        long id = uploads.store(owner, "plan.md", "text/markdown", "Phase 1".getBytes(StandardCharsets.UTF_8));
        assertThat(chatContext.uploadText(id, owner).orElseThrow()).isEqualTo("Datei: plan.md\nPhase 1");
        assertThat(chatContext.uploadText(id, other)).isEmpty();
    }

    @Test void binaryTextUploadAndPdfAreSkipped() {
        long pdf = java.util.Objects.requireNonNull(jdbc.queryForObject("""
                insert into upload(owner_id, filename, content_type, size_bytes, content)
                values (?, 'a.pdf', 'application/pdf', 4, decode('25504446', 'hex')) returning id
                """, Long.class, owner.value()));
        assertThat(chatContext.uploadText(pdf, owner)).isEmpty();
    }

    private UserId user(String email) {
        Long id = jdbc.queryForObject("""
                insert into app_user(email, name, role, status, created_at, updated_at)
                values (?, ?, 'USER', 'ACTIVE', now(), now()) returning id
                """, Long.class, email, email.substring(0, email.indexOf('@')));
        return new UserId(java.util.Objects.requireNonNull(id));
    }
}
