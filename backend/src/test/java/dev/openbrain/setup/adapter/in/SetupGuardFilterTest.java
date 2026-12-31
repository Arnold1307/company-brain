package dev.openbrain.setup.adapter.in;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class SetupGuardFilterTest {

    @Test
    void serviceEndpointsStayOpenDuringSetup() {
        assertThat(SetupGuardFilter.isGuardedApiPath("/api/local/pages")).isFalse();
        assertThat(SetupGuardFilter.isGuardedApiPath("/api/reviews/merge-request")).isFalse();
        assertThat(SetupGuardFilter.isGuardedApiPath("/api/setup")).isFalse();
        assertThat(SetupGuardFilter.isGuardedApiPath("/api/knowledge/search")).isTrue();
    }
}
