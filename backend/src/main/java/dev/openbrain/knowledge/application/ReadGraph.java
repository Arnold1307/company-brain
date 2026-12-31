package dev.openbrain.knowledge.application;

import dev.openbrain.identity.AccessScope;
import dev.openbrain.knowledge.application.GraphView.Edge;
import dev.openbrain.knowledge.application.GraphView.Kind;
import dev.openbrain.knowledge.application.GraphView.Node;
import dev.openbrain.knowledge.application.port.KnowledgeStore;
import dev.openbrain.knowledge.application.port.KnowledgeStore.NoteLink;
import dev.openbrain.knowledge.application.port.KnowledgeStore.ProjectMention;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Builds the knowledge map from the readable vault: one node per note, one per readable project a note names, an edge
 * per resolved link and per mention. Without the vault the map is empty, whatever projects are readable.
 */
public class ReadGraph {

    private final KnowledgeStore store;

    public ReadGraph(KnowledgeStore store) {
        this.store = store;
    }

    public GraphView read(AccessScope scope) {
        Map<String, Node> nodes = new LinkedHashMap<>();
        for (NoteEntry note : store.vaultNotes(scope)) {
            String id = noteId(note.path());
            nodes.put(id, new Node(id, Kind.NOTE, note.title()));
        }
        Set<Edge> edges = new LinkedHashSet<>();
        for (NoteLink link : store.vaultLinks(scope)) {
            String from = noteId(link.fromPath());
            String to = noteId(link.toPath());
            if (nodes.containsKey(from) && nodes.containsKey(to) && !from.equals(to)) {
                edges.add(new Edge(from, to));
            }
        }
        for (ProjectMention mention : store.projectMentions(scope)) {
            String from = noteId(mention.notePath());
            if (nodes.containsKey(from)) {
                String to = "project:" + mention.project();
                nodes.putIfAbsent(to, new Node(to, Kind.PROJECT, mention.displayName()));
                edges.add(new Edge(from, to));
            }
        }
        return new GraphView(new ArrayList<>(nodes.values()), List.copyOf(edges));
    }

    private static String noteId(String path) {
        return "note:" + path;
    }
}
