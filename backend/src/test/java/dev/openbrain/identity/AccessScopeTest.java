package dev.openbrain.identity;

import static org.assertj.core.api.Assertions.assertThat;

import dev.openbrain.catalog.SourceId;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** The rules of the scope object itself, without Spring or GitLab. */
class AccessScopeTest {

    private static final SourceId VAULT = new SourceId(1);
    private static final SourceId SHOP = new SourceId(2);

    @Test
    void canReadAllOfAnEmptyCollectionIsFalse() {
        assertThat(new AccessScope(new UserId(7), Set.of(VAULT, SHOP)).canReadAll(List.of())).isFalse();
    }

    @Test
    void emptyScopeCanReadNothingEvenAnEmptyCollection() {
        AccessScope none = new AccessScope(new UserId(7), Set.of());
        assertThat(none.canReadAll(List.of())).isFalse();
        assertThat(none.canReadAll(List.of(VAULT))).isFalse();
    }

    @Test
    void canReadAllNeedsEverySource() {
        AccessScope scope = new AccessScope(new UserId(7), Set.of(VAULT));
        assertThat(scope.canReadAll(List.of(VAULT))).isTrue();
        assertThat(scope.canReadAll(List.of(VAULT, SHOP))).isFalse();
    }
}
