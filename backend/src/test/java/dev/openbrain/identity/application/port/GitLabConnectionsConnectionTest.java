package dev.openbrain.identity.application.port;

import static org.assertj.core.api.Assertions.assertThat;

import dev.openbrain.identity.application.port.GitLabConnections.Connection;
import dev.openbrain.platform.EncryptedToken;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/** Sichert ab, dass {@link Connection#toString()} den PAT nie ausgibt. */
class GitLabConnectionsConnectionTest {

    private static final EncryptedToken PAT = new EncryptedToken("key-v1", new byte[] {1, 2, 3}, new byte[] {4, 5, 6});

    private static Connection connection(@Nullable Set<String> scopes) {
        return new Connection(7L, "anna", "Anna Test", PAT, scopes, null, true, Instant.EPOCH, false);
    }

    @Test
    void toStringMaskiertDenPatUndNenntNurIdUndUsername() {
        String text = connection(Set.of("read_api")).toString();

        assertThat(text).isEqualTo("Connection[gitlabUserId=7, username=anna, pat=***]");
        assertThat(text).doesNotContain("key-v1").doesNotContain("Anna Test");
    }

    @Test
    void scopesBleibenNullWennGitLabSieNichtNennt() {
        Connection connection = connection(null);

        assertThat(connection.scopes()).isNull();
        assertThat(connection.toString()).contains("username=anna");
    }

    @Test
    void scopesWerdenBeimBauenKopiert() {
        Set<String> scopes = new HashSet<>(Set.of("read_api"));

        Connection connection = connection(scopes);
        scopes.add("write_repository");

        assertThat(connection.scopes()).containsExactly("read_api");
    }
}
