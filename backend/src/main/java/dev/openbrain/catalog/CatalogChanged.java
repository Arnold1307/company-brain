package dev.openbrain.catalog;

/** Published whenever {@link CatalogHolder} rebuilds a complete catalog at runtime. */
public record CatalogChanged(Catalog catalog) {}
