package dev.openbrain.assistant;

import static dev.openbrain.identity.AccessScopeTestSupport.scopeOf;
import static org.assertj.core.api.Assertions.assertThat;

import dev.openbrain.PostgresTestBase;
import dev.openbrain.assistant.application.ChatId;
import dev.openbrain.assistant.application.GetChat;
import dev.openbrain.assistant.application.port.ChatRepository;
import dev.openbrain.assistant.domain.Citation;
import dev.openbrain.assistant.domain.Mode;
import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.identity.UserId;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class ChatAccessIT extends PostgresTestBase {
    @Autowired ChatRepository chats;
    @Autowired GetChat getChat;
    @Autowired JdbcTemplate jdbc;
    private UserId owner;
    private UserId other;
    private SourceId shop;

    @BeforeEach void setUp() {
        jdbc.update("delete from chat");
        jdbc.update("delete from app_user");
        owner = user("owner@example.test");
        other = user("other@example.test");
        shop = new SourceId(java.util.Objects.requireNonNull(
                jdbc.queryForObject("select id from source where gitlab_path='shop/backend'", Long.class)));
    }

    @Test void chatOfOtherUserIsNotFound() {
        ChatId chat = chats.create(owner);
        assertThat(chats.find(chat, other)).isEmpty();
    }

    @Test void revokedSourceHidesWholeAnswer() {
        ChatId chat = chats.create(owner);
        chats.append(chat, owner, "user", "Wie lange?", Mode.FRAGE, List.of(), Set.of());
        chats.append(chat, owner, "assistant", "14 Tage [S1]", Mode.FRAGE,
                List.of(new Citation("S1", shop, "fachlich/Retouren.md", "frist", RefKind.LIVE,
                        "a1f3c90000000000000000000000000000000000", false)), Set.of(shop));

        var visible = getChat.get(chat, owner, scopeOf()).orElseThrow();
        var answer = visible.messages().get(1);
        assertThat(answer.text()).isEqualTo(GetChat.UNAVAILABLE);
        assertThat(answer.citations()).isEmpty();
        assertThat(answer.unavailable()).isTrue();
    }

    @Test void answerWithoutCitationsIsHiddenWhenItsSourceIsRevoked() {
        ChatId chat = chats.create(owner);
        chats.append(chat, owner, "user", "Idee?", Mode.IDEEN, List.of(), Set.of());
        chats.append(chat, owner, "assistant", "Idee: Fristen prüfen.", Mode.IDEEN, List.of(), Set.of(shop));

        assertThat(getChat.get(chat, owner, scopeOf(shop)).orElseThrow().messages().get(1).text())
                .isEqualTo("Idee: Fristen prüfen.");
        var hidden = getChat.get(chat, owner, scopeOf()).orElseThrow().messages().get(1);
        assertThat(hidden.text()).isEqualTo(GetChat.UNAVAILABLE);
        assertThat(hidden.unavailable()).isTrue();
    }

    private UserId user(String email) {
        Long id = jdbc.queryForObject("""
                insert into app_user(email, name, role, status, created_at, updated_at)
                values (?, ?, 'USER', 'ACTIVE', now(), now()) returning id
                """, Long.class, email, email.substring(0, email.indexOf('@')));
        return new UserId(java.util.Objects.requireNonNull(id));
    }
}
