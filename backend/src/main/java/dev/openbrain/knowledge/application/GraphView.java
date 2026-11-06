package dev.openbrain.knowledge.application;

import java.util.List;

/**
 * The knowledge map: vault notes and the projects they name in their frontmatter field {@code projects}, joined by
 * resolved wikilinks and by those mentions. Node ids are {@code note:<path>} and {@code project:<gitlab path>}.
 */
public record GraphView(List<Node> nodes, List<Edge> edges) {

    public GraphView {
        nodes = List.copyOf(nodes);
        edges = List.copyOf(edges);
    }

    public enum Kind {
        NOTE,
        PROJECT
    }

    public record Node(String id, Kind kind, String label) {}

    public record Edge(String from, String to) {}
}
