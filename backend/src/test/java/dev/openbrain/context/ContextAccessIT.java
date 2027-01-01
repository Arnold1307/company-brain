package dev.openbrain.context;

import static org.assertj.core.api.Assertions.assertThat;

import dev.openbrain.PostgresTestBase;
import dev.openbrain.context.application.CircleService;
import dev.openbrain.context.application.CircleView;
import dev.openbrain.context.application.UploadService;
import dev.openbrain.context.domain.UploadRules;
import dev.openbrain.identity.UserId;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.servlet.autoconfigure.MultipartProperties;
import org.springframework.jdbc.core.JdbcTemplate;

class ContextAccessIT extends PostgresTestBase {
    @Autowired CircleService circles;
    @Autowired UploadService uploads;
    @Autowired JdbcTemplate jdbc;
    @Autowired MultipartProperties multipart;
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

    @Test void privateCircleIsInvisibleToOthers() {
        long id = circles.create(owner, "Vertrieb", null, "private", List.of());
        assertThat(circles.get(id, owner)).isPresent();
        assertThat(circles.get(id, other)).isEmpty();
        assertThat(circles.listOwn(other)).isEmpty();
    }

    @Test void sharedCircleIsReadableButNotWritableByOthers() {
        long id = circles.create(owner, "Team", "gemeinsam", "shared", List.of());
        assertThat(circles.get(id, other)).isPresent();
        assertThat(circles.replace(id, other, "gekapert", null, "shared", List.of())).isFalse();
        assertThat(circles.delete(id, other)).isFalse();
        assertThat(circles.get(id, owner)).map(CircleView::name).contains("Team");
    }

    @Test void itemsAreStoredInOrderAndReplacedAsAWhole() {
        long id = circles.create(owner, "Chat", null, "private", List.of(
                new CircleService.ItemInput("prompt", "Ton", true, false, "{\"systemPrompt\":\"knapp\"}"),
                new CircleService.ItemInput("skill", "Zusammenfassen", false, false, "{}")));
        assertThat(circles.get(id, owner).orElseThrow().items()).extracting(CircleView.ItemView::name)
                .containsExactly("Ton", "Zusammenfassen");

        circles.replace(id, owner, "Chat", null, "private", List.of(
                new CircleService.ItemInput("data", "Glossar", true, false, "{}")));
        assertThat(circles.get(id, owner).orElseThrow().items()).extracting(CircleView.ItemView::name)
                .containsExactly("Glossar");
    }

    @Test void uploadIsOnlyReadableByOwner() {
        long id = uploads.store(owner, "notiz.md", "text/markdown",
                "Hallo Quartalsbericht".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertThat(uploads.get(id, owner)).isPresent();
        assertThat(uploads.get(id, other)).isEmpty();
        assertThat(uploads.delete(id, other)).isFalse();
        assertThat(uploads.listOwn(other)).isEmpty();
        assertThat(uploads.search(owner, "Quartalsbericht"))
                .extracting(dev.openbrain.context.application.port.UploadRepository.UploadSearchHit::uploadId)
                .containsExactly(id);
        assertThat(uploads.search(other, "Quartalsbericht")).isEmpty();
    }

    @Test void serverAcceptsUploadsUpToTheDocumentedLimit() {
        assertThat(multipart.getMaxFileSize().toBytes()).isEqualTo(UploadRules.MAX_BYTES);
        assertThat(multipart.getMaxRequestSize().toBytes()).isGreaterThan(UploadRules.MAX_BYTES);
    }

    private UserId user(String email) {
        Long id = jdbc.queryForObject("""
                insert into app_user(email, name, role, status, created_at, updated_at)
                values (?, ?, 'USER', 'ACTIVE', now(), now()) returning id
                """, Long.class, email, email.substring(0, email.indexOf('@')));
        return new UserId(java.util.Objects.requireNonNull(id));
    }
}
