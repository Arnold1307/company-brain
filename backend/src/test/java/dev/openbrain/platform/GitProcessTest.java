package dev.openbrain.platform;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** Argument gates only: every refused call throws before any git process starts, so no repository is needed. */
class GitProcessTest {

    private final GitProcess git = new GitProcess();
    private final Path dir = Path.of(".");

    @Test
    void readPathRefusesConfigWrites() {
        assertThatThrownBy(() -> git.run(dir, Optional.empty(), List.of("config", "--unset", "remote.origin.url"), Map.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> git.run(dir, Optional.empty(), List.of("config", "remote.origin.pushurl", "https://evil.example/x.git"), Map.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void readPathRefusesConfigHiddenBehindOptions() {
        assertThatThrownBy(() -> git.run(dir, Optional.empty(), List.of("-c", "alias.x=config", "config", "--list"), Map.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void readPathRefusesEveryWriteSubcommand() {
        for (String sub : List.of("push", "commit", "merge", "worktree", "remote", "reset")) {
            assertThatThrownBy(() -> git.run(dir, Optional.empty(), List.of(sub), Map.of()))
                    .as(sub)
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

}
