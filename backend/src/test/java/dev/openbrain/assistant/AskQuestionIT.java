package dev.openbrain.assistant;

import static dev.openbrain.identity.AccessScopeTestSupport.scopeOf;
import static org.assertj.core.api.Assertions.assertThat;

import dev.openbrain.PostgresTestBase;
import dev.openbrain.assistant.application.AskQuestion;
import dev.openbrain.assistant.application.ChatId;
import dev.openbrain.assistant.application.ChatPromptLibrary;
import dev.openbrain.assistant.application.ModelAnswer;
import dev.openbrain.assistant.application.PageRef;
import dev.openbrain.assistant.application.port.ChatRepository;
import dev.openbrain.assistant.domain.Mode;
import dev.openbrain.catalog.CommitSha;
import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.identity.CurrentUser;
import dev.openbrain.identity.Role;
import dev.openbrain.identity.UserId;
import dev.openbrain.knowledge.DocumentInput;
import dev.openbrain.knowledge.DocumentType;
import dev.openbrain.knowledge.KnowledgeWriter;
import dev.openbrain.knowledge.SectionInput;
import dev.openbrain.knowledge.SnapshotId;
import dev.openbrain.testsupport.FakeAi;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;

/** Real search and chat persistence with deterministic AI; this test never calls an external model. */
@Import(AskQuestionIT.Config.class)
class AskQuestionIT extends PostgresTestBase {
    @TestConfiguration
    static class Config {
        @Bean @Primary FakeAi fakeAi() { return new FakeAi(); }
    }

    @Autowired AskQuestion ask;
    @Autowired ChatRepository chats;
    @Autowired KnowledgeWriter writer;
    @Autowired FakeAi ai;
    @Autowired JdbcTemplate jdbc;

    private SourceId shop;
    private SourceId vault;
    private CurrentUser user;
    private ChatId chat;

    @BeforeEach void setUp() {
        jdbc.update("delete from chat");
        jdbc.update("delete from source_snapshot");
        jdbc.update("delete from app_user");
        Long userId = jdbc.queryForObject("""
                insert into app_user(email, name, role, status, created_at, updated_at)
                values ('ask@example.test', 'Ask Test', 'USER', 'ACTIVE', now(), now()) returning id
                """, Long.class);
        user = new CurrentUser(new UserId(java.util.Objects.requireNonNull(userId)), "ask@example.test", "Ask Test", Role.USER);
        chat = chats.create(user.id());
        shop = source("shop/backend");
        vault = source("wissen/company-vault");
        ai.recover();
        ai.respond(new ModelAnswer("Die Frist beträgt 14 Tage.", List.of("S1")));
        add(shop, RefKind.LIVE, "fachlich/Retouren.md", "Retourenfrist beträgt 14 Tage");
        add(vault, RefKind.MAIN, "fachlich/Notiz.md", "Freigegebener Kontext zum Retouren-Test");
    }

    @Test void answerCitesUsedSectionWithCommitAndPersistsIt() {
        var result = ask.answer(user, scopeOf(shop), chat, "Retourenfrist", Mode.FRAGE,
                Set.of(shop), PageRef.none());

        assertThat(result.citations()).singleElement().satisfies(citation -> {
            assertThat(citation.path()).isEqualTo("fachlich/Retouren.md");
            assertThat(citation.commit()).isEqualTo("0000000000000000000000000000000000000001");
        });
        assertThat(chats.find(chat, user.id()).orElseThrow().messages()).hasSize(2);
    }

    @Test void noEvidenceDoesNotCallModelUnlessIdeasMode() {
        int before = ai.structuredCalls();
        var noEvidence = ask.answer(user, scopeOf(shop), chat, "Ein Thema ohne freigegebene Quelle", Mode.FRAGE,
                Set.of(shop), PageRef.none());
        assertThat(noEvidence.text()).contains("keinen Beleg");
        assertThat(ai.structuredCalls()).isEqualTo(before);

        ask.answer(user, scopeOf(shop), chat, "Ein Thema ohne freigegebene Quelle", Mode.IDEEN,
                Set.of(shop), PageRef.none());
        assertThat(ai.structuredCalls()).isEqualTo(before + 1);
        assertThat(java.util.Objects.requireNonNull(ai.lastPrompt()).template()).contains("als Idee kennzeichnen");
    }

    @Test void pageContextIsLoadedServerSideAndForeignPageIsIgnored() {
        ask.answer(user, scopeOf(vault), chat, "Freigegebener Kontext", Mode.FRAGE, Set.of(vault),
                new PageRef(PageRef.PageKind.DOCUMENT, null, vault, "fachlich/Notiz.md"));
        assertThat(java.util.Objects.requireNonNull(ai.lastPrompt()).template()).contains("Freigegebener Kontext zum Retouren-Test");

        ask.answer(user, scopeOf(vault), chat, "Freigegebener Kontext", Mode.FRAGE, Set.of(vault),
                new PageRef(PageRef.PageKind.DOCUMENT, null, shop, "fachlich/Retouren.md"));
        assertThat(java.util.Objects.requireNonNull(ai.lastPrompt()).template()).doesNotContain("Retourenfrist beträgt 14 Tage");
    }

    @Test void foreignSourceTextNeverEntersPromptAndDevelopCitationIsMarkedNotLive() {
        add(shop, RefKind.DEVELOP, "fachlich/Entwurf.md", "Retourenfrist im offenen Entwurf 30 Tage");
        var result = ask.answer(user, scopeOf(vault), chat, "Freigegebener Kontext", Mode.FRAGE,
                Set.of(vault, shop), PageRef.none());
        assertThat(java.util.Objects.requireNonNull(ai.lastPrompt()).template()).doesNotContain("Retourenfrist im offenen Entwurf 30 Tage");
        assertThat(result.citations()).allMatch(citation -> citation.source().equals(vault));

        ai.respond(new ModelAnswer("Die Frist ist im aktuellen Entwurf 30 Tage.", List.of("S1")));
        var develop = ask.answer(user, scopeOf(shop), chat, "Entwurf 30 Tage", Mode.FRAGE,
                Set.of(shop), PageRef.none());
        assertThat(develop.citations()).anyMatch(citation -> citation.notLive());
    }

    private SourceId source(String path) {
        Long id = jdbc.queryForObject("select id from source where gitlab_path = ?", Long.class, path);
        return new SourceId(java.util.Objects.requireNonNull(id));
    }

    private void add(SourceId source, RefKind ref, String path, String text) {
        SnapshotId snapshot = writer.beginSnapshot(source, ref, new CommitSha(String.format("%040x", ref == RefKind.DEVELOP ? 2 : 1)));
        writer.addDocument(snapshot, new DocumentInput(path, DocumentType.DOC, "Test", Map.of(), List.of(), List.of(),
                List.of(new SectionInput(List.of("Frist"), "frist", text, "hash-" + text.hashCode())),
                new CommitSha(String.format("%040x", ref == RefKind.DEVELOP ? 2 : 1)), Instant.parse("2026-08-01T10:00:00Z"), "Test"));
        writer.activate(snapshot);
    }
}
