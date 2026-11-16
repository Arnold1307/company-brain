package dev.openbrain.drift;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import dev.openbrain.catalog.AiSettings;
import dev.openbrain.catalog.AuthSettings;
import dev.openbrain.catalog.Catalog;
import dev.openbrain.catalog.GitLabSettings;
import dev.openbrain.catalog.ProjectSource;
import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.catalog.SourceKind;
import dev.openbrain.catalog.SourceRef;
import dev.openbrain.catalog.VaultSettings;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.identity.AccessScopeResolver;
import dev.openbrain.knowledge.DocumentType;
import dev.openbrain.knowledge.application.DocumentView;
import dev.openbrain.knowledge.application.Freshness;
import dev.openbrain.knowledge.application.ReadDocument;
import dev.openbrain.drift.application.ResolveOwners;
import dev.openbrain.drift.application.SourceFile;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ResolveOwnersTest {
    private static final SourceId VAULT = new SourceId(1);
    private static final SourceId PROJECT = new SourceId(2);
    private final ReadDocument documents = mock(ReadDocument.class);
    private final AccessScopeResolver scopes = mock(AccessScopeResolver.class);
    private Catalog catalog;

    @BeforeEach
    void setUp() {
        ProjectSource project = new ProjectSource(new SourceRef(PROJECT, SourceKind.PROJECT, "team/shop"), "Shop",
                "develop", "main", "CHANGELOG.md", "README.md", List.of("docs"), List.of("fachlich"),
                List.of(), List.of("b"));
        catalog = new Catalog(new SourceRef(VAULT, SourceKind.VAULT, "team/vault"),
                new VaultSettings("main", List.of("**/*.md"), List.of(), "inbox", List.of("default-owner")),
                List.of(project), new AiSettings("", "", "", "", 1, 1),
                new GitLabSettings("", "", ""), new AuthSettings(false));
        when(scopes.forVault(VAULT))
                .thenReturn(mock(AccessScope.class));
    }

    @Test
    void noteOwnerBeatsDefault() {
        when(documents.read(org.mockito.ArgumentMatchers.any(AccessScope.class), org.mockito.ArgumentMatchers.eq(VAULT),
                org.mockito.ArgumentMatchers.eq("fachlich/note.md"), org.mockito.ArgumentMatchers.isNull()))
                .thenReturn(document(VAULT, "fachlich/note.md", Map.of("owner", "mweber")));
        assertThat(resolver().forSources(List.of(new SourceFile(VAULT, "fachlich/note.md"))))
                .containsExactly("mweber");
    }

    @Test
    void noteWithoutOwnerUsesDefault() {
        when(documents.read(org.mockito.ArgumentMatchers.any(AccessScope.class), org.mockito.ArgumentMatchers.eq(VAULT),
                org.mockito.ArgumentMatchers.eq("fachlich/note.md"), org.mockito.ArgumentMatchers.isNull()))
                .thenReturn(document(VAULT, "fachlich/note.md", Map.of()));
        assertThat(resolver().forSources(List.of(new SourceFile(VAULT, "fachlich/note.md"))))
                .containsExactly("default-owner");
    }

    @Test
    void ownerListInFrontmatterIsAccepted() {
        when(documents.read(org.mockito.ArgumentMatchers.any(AccessScope.class), org.mockito.ArgumentMatchers.eq(VAULT),
                org.mockito.ArgumentMatchers.eq("fachlich/note.md"), org.mockito.ArgumentMatchers.isNull()))
                .thenReturn(document(VAULT, "fachlich/note.md", Map.of("owner", List.of("a", "b"))));
        assertThat(resolver().forSources(List.of(new SourceFile(VAULT, "fachlich/note.md"))))
                .containsExactlyInAnyOrder("a", "b");
    }

    @Test
    void invalidOwnerValueFallsBackToDefault() {
        when(documents.read(org.mockito.ArgumentMatchers.any(AccessScope.class), org.mockito.ArgumentMatchers.eq(VAULT),
                org.mockito.ArgumentMatchers.eq("fachlich/note.md"), org.mockito.ArgumentMatchers.isNull()))
                .thenReturn(document(VAULT, "fachlich/note.md", Map.of("owner", 42)));
        assertThat(resolver().forSources(List.of(new SourceFile(VAULT, "fachlich/note.md"))))
                .containsExactly("default-owner");
    }

    @Test
    void findingCombinesBothSidesWithoutDuplicates() {
        when(documents.read(org.mockito.ArgumentMatchers.any(AccessScope.class), org.mockito.ArgumentMatchers.eq(VAULT),
                org.mockito.ArgumentMatchers.eq("fachlich/note.md"), org.mockito.ArgumentMatchers.isNull()))
                .thenReturn(document(VAULT, "fachlich/note.md", Map.of("owner", "a")));
        assertThat(resolver().forSources(List.of(new SourceFile(VAULT, "fachlich/note.md"),
                new SourceFile(PROJECT, "docs/README.md")))).containsExactlyInAnyOrder("a", "b");
    }

    @Test
    void noteOutsideVaultPathsStillResolvesFrontmatterOwner() {
        when(documents.read(org.mockito.ArgumentMatchers.any(AccessScope.class), org.mockito.ArgumentMatchers.eq(VAULT),
                org.mockito.ArgumentMatchers.eq("other/note.md"), org.mockito.ArgumentMatchers.isNull()))
                .thenReturn(document(VAULT, "other/note.md", Map.of("owner", "jdoe")));
        assertThat(resolver().forSources(List.of(new SourceFile(VAULT, "other/note.md"))))
                .containsExactly("jdoe");
    }

    @Test
    void noOwnersProducesSourceScopedStatusNote() {
        ProjectSource ownerless = new ProjectSource(new SourceRef(PROJECT, SourceKind.PROJECT, "team/shop"), "Shop",
                "develop", "main", "CHANGELOG.md", "README.md", List.of("docs"), List.of("fachlich"), List.of());
        catalog = new Catalog(catalog.vault(), new VaultSettings("main", List.of(), List.of(), "inbox"),
                List.of(ownerless), catalog.ai(), catalog.gitlab(), catalog.auth());
        assertThat(resolver().notes()).anySatisfy(note -> {
            assertThat(note.source()).isEqualTo(PROJECT);
            assertThat(note.message()).contains("Keine Verantwortlichen");
        });
    }

    private ResolveOwners resolver() {
        return new ResolveOwners(dev.openbrain.testsupport.CatalogHolders.fixed(catalog), documents, scopes);
    }

    private static DocumentView document(SourceId source, String path, Map<String, Object> frontmatter) {
        return new DocumentView(source, path, RefKind.MAIN, DocumentType.NOTE, "Note", frontmatter, List.of(),
                List.of(), List.of(), "a".repeat(40), "a".repeat(40), "Mara", new Freshness(0, Instant.EPOCH));
    }
}
