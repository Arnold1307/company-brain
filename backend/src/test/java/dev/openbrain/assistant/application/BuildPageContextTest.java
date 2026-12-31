package dev.openbrain.assistant.application;

import static dev.openbrain.identity.AccessScopeTestSupport.scopeOf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import dev.openbrain.catalog.SourceId;
import dev.openbrain.changes.application.ListChanges;
import dev.openbrain.drift.application.FindingView;
import dev.openbrain.drift.application.ListFindings;
import dev.openbrain.drift.domain.FindingId;
import dev.openbrain.drift.domain.FindingOrigin;
import dev.openbrain.drift.domain.FindingStatus;
import dev.openbrain.drift.domain.FindingType;
import dev.openbrain.knowledge.application.ReadDocument;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class BuildPageContextTest {
    private final SourceId shop = new SourceId(2);
    private final SourceId vault = new SourceId(3);
    private final ListFindings findings = mock(ListFindings.class);
    private final BuildPageContext context = new BuildPageContext(mock(ReadDocument.class), mock(ListChanges.class), findings);

    @Test void foreignFindingSourceIsNotLoaded() {
        when(findings.findById(any(), anyLong())).thenReturn(Optional.of(finding(Set.of(shop))));
        PageContext loaded = context.build(scopeOf(vault), new PageRef(PageRef.PageKind.FINDING, "7", null, null));
        assertThat(loaded.text()).isEmpty();
        assertThat(loaded.sources()).isEmpty();
    }

    @Test void findingOfReadableSourceIsLoadedAndItsSourceIsReported() {
        when(findings.findById(any(), anyLong())).thenReturn(Optional.of(finding(Set.of(vault))));
        PageContext loaded = context.build(scopeOf(vault), new PageRef(PageRef.PageKind.FINDING, "7", null, null));
        assertThat(loaded.text()).contains("Befund: Retourenfrist");
        assertThat(loaded.sources()).containsExactly(vault);
    }

    private static FindingView finding(Set<SourceId> sources) {
        return new FindingView(new FindingId(7), FindingType.WIDERSPRUCH, sources, FindingOrigin.NEU, FindingStatus.OFFEN,
                "stage", "Retourenfrist", "Die Frist widerspricht sich.", List.of(), List.of(), Instant.EPOCH, List.of(),
                dev.openbrain.drift.domain.FindingCheckState.GEPRUEFT);
    }
}
