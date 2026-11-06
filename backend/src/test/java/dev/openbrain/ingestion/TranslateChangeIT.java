package dev.openbrain.ingestion;

import static dev.openbrain.identity.AccessScopeTestSupport.scopeOf;
import static dev.openbrain.identity.AccessScopeTestSupport.scopeOfAs;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.openbrain.catalog.RefKind;
import dev.openbrain.changes.ChangeId;
import dev.openbrain.changes.application.ChangeFilter;
import dev.openbrain.changes.application.ChangeView;
import dev.openbrain.changes.application.ListChanges;
import dev.openbrain.assistant.application.TranslateChange;
import dev.openbrain.assistant.application.TranslationUnavailable;
import dev.openbrain.assistant.application.TranslationView;
import dev.openbrain.ingestion.application.SyncSource;
import dev.openbrain.platform.ai.PromptRef;
import dev.openbrain.identity.UserId;
import dev.openbrain.testsupport.FakeAi;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

@Import(TranslateChangeIT.AiConfig.class)
class TranslateChangeIT extends SyncTestBase {

    @TestConfiguration(proxyBeanMethods = false)
    static class AiConfig {
        @Bean @Primary FakeAi fakeAi() { return new FakeAi(); }
    }

    @Autowired SyncSource syncSource;
    @Autowired ListChanges listChanges;
    @Autowired TranslateChange translate;
    @Autowired FakeAi ai;
    SyncTestRemote repo;

    @BeforeEach
    void setupRemote() throws Exception {
        jdbc.update("delete from translation_cache");
        ai.recover();
        ai.respond(new TranslateChange.ModelTranslation("Die Express-Lieferung ist verfügbar."));
        repo = new SyncTestRemote(tmp, "shop")
                .commit("README.md", "# Shop\n")
                .commit("CHANGELOG.md", "## [Unreleased]\n### Added\n- Express delivery is available.\n")
                .publish("prod");
        SyncTestRemote vaultRepo = new SyncTestRemote(tmp, "vault")
                .commit("fachlich/Versand.md", "# Versand\nExpress delivery is available.\n")
                .publish("main");
        REMOTES.put(SHOP_PATH, repo.bare);
        REMOTES.put(VAULT_PATH, vaultRepo.bare);
        syncSource.sync(shop, RefKind.DEVELOP);
    }

    private ChangeView change() {
        return listChanges.list(scopeOf(shop), new ChangeFilter(null, null, null, null, null)).items().stream()
                .filter(item -> item.source().equals(shop))
                .findFirst()
                .orElseThrow();
    }

    @Test
    void generatedOncePerContentHashAndPrompt() {
        ChangeId id = change().id();
        int before = ai.structuredCalls();
        TranslationView first = translate.get(scopeOf(shop), id, prompt("v1"));
        TranslationView second = translate.get(scopeOf(shop), id, prompt("v1"));
        assertThat(first.text()).isEqualTo(second.text());
        assertThat(first.generatedByAi()).isTrue();
        assertThat(ai.structuredCalls()).isEqualTo(before + 1);
    }

    @Test
    void cachedTranslationIsSharedAcrossUsers() {
        ChangeId id = change().id();
        int before = ai.structuredCalls();
        translate.get(scopeOfAs(new UserId(101), shop), id, prompt("v1"));
        translate.get(scopeOfAs(new UserId(202), shop), id, prompt("v1"));
        assertThat(ai.structuredCalls()).isEqualTo(before + 1);
    }

    @Test
    void foreignChangeIs404EvenIfCached() {
        ChangeId id = change().id();
        int before = ai.structuredCalls();
        translate.get(scopeOf(shop), id, prompt("v1"));
        assertThatThrownBy(() -> translate.get(scopeOf(vault), id, prompt("v1")))
                .isInstanceOf(TranslationUnavailable.ChangeNotReadable.class);
        assertThat(ai.structuredCalls()).isEqualTo(before + 1);
    }

    @Test
    void outageIsNotCachedAndRecoveryRetries() {
        ChangeId id = change().id();
        int before = ai.structuredCalls();
        ai.fail();
        assertThatThrownBy(() -> translate.get(scopeOf(shop), id, prompt("v1")))
                .isInstanceOf(TranslationUnavailable.AiUnavailable.class);
        ai.recover();
        assertThat(translate.get(scopeOf(shop), id, prompt("v1")).text())
                .isEqualTo("Die Express-Lieferung ist verfügbar.");
        assertThat(ai.structuredCalls()).isEqualTo(before + 1);
    }

    @Test
    void changedTextCreatesNewTranslationAndPromptVersionIsSeparate() throws Exception {
        ChangeId first = change().id();
        int before = ai.structuredCalls();
        translate.get(scopeOf(shop), first, prompt("v1"));
        repo.commit("CHANGELOG.md", "## [Unreleased]\n### Added\n- Express delivery can be selected.\n").publish("main");
        syncSource.sync(shop, RefKind.DEVELOP);
        ChangeView changed = listChanges.list(scopeOf(shop), new ChangeFilter(null, null, null, null, null)).items().stream()
                .filter(item -> item.source().equals(shop))
                .filter(item -> item.text().contains("selected"))
                .findFirst()
                .orElseThrow();
        ai.respond(new TranslateChange.ModelTranslation("Express kann ausgewählt werden."));
        translate.get(scopeOf(shop), changed.id(), prompt("v1"));
        translate.get(scopeOf(shop), changed.id(), prompt("v2"));
        assertThat(ai.structuredCalls()).isEqualTo(before + 3);
    }

    private static PromptRef prompt(String version) {
        return new PromptRef(version, "Translate this changelog entry: {{original}}");
    }
}
