package dev.openbrain.catalog;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Holds the currently active {@link Catalog} snapshot and rebuilds it on demand when settings or sources change.
 * Always returns an empty optional instead of failing startup when setup is still incomplete.
 */
public final class CatalogHolder {

    private final AtomicReference<Optional<Catalog>> current = new AtomicReference<>(Optional.empty());
    private final Supplier<Optional<Catalog>> loader;
    private final Consumer<CatalogChanged> publisher;

    public CatalogHolder(Supplier<Optional<Catalog>> loader, Consumer<CatalogChanged> publisher) {
        this.loader = loader;
        this.publisher = publisher;
    }

    public Optional<Catalog> current() {
        return current.get();
    }

    public Catalog require() {
        return current.get().orElseThrow(() -> new SetupRequiredException("Open Brain is not configured yet"));
    }

    public synchronized void initSilently() {
        current.set(loader.get());
    }

    public synchronized void reload() {
        Optional<Catalog> built = loader.get();
        current.set(built);
        built.ifPresent(c -> publisher.accept(new CatalogChanged(c)));
    }
}
