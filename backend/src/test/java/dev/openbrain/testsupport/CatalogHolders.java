package dev.openbrain.testsupport;

import dev.openbrain.catalog.Catalog;
import dev.openbrain.catalog.CatalogHolder;
import java.util.Optional;

/** Test helpers for constructing {@link CatalogHolder} instances without Spring or a database. */
public final class CatalogHolders {

    private CatalogHolders() {}

    public static CatalogHolder fixed(Catalog catalog) {
        CatalogHolder holder = new CatalogHolder(() -> Optional.of(catalog), event -> {});
        holder.initSilently();
        return holder;
    }

    public static CatalogHolder empty() {
        return new CatalogHolder(Optional::empty, event -> {});
    }
}
