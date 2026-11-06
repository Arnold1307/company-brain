package dev.openbrain.drift.adapter.in;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

import dev.openbrain.catalog.CommitSha;
import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.drift.application.CheckDocGap;
import dev.openbrain.ingestion.events.SnapshotActivated;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class DocGapListenerTest {

    @Test
    void checkFailureDoesNotReachTheSync() {
        CheckDocGap check = mock(CheckDocGap.class);
        doThrow(new IllegalStateException("database down")).when(check).onSnapshot(any());

        assertThatCode(() -> new DocGapListener(check).onSnapshotActivated(new SnapshotActivated(
                        new SourceId(2), RefKind.DEVELOP, new CommitSha("a".repeat(40)), Optional.empty(), false)))
                .doesNotThrowAnyException();
    }
}
