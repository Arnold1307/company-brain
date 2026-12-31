package dev.openbrain.ingestion.domain;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Resolves wikilinks to vault paths the way Obsidian does: by short name or by path suffix, ignoring case. */
public final class LinkResolver {

    private LinkResolver() {}

    public static List<ResolvedLink> resolve(List<RawLink> links, Set<String> allPaths) {
        return links.stream().map(link -> resolveOne(link, allPaths)).toList();
    }

    private static ResolvedLink resolveOne(RawLink link, Set<String> allPaths) {
        String target = normalise(link.target());
        if (target.isEmpty()) {
            // [[#Heading]] points into the same note; [[|alias]] and [[ ]] point nowhere.
            LinkState state = link.heading() != null ? LinkState.RESOLVED : LinkState.DEAD;
            return new ResolvedLink(link, state, List.of());
        }
        // Obsidian behaviour: a match on the whole path (e.g. a note in the vault root) wins over suffix matches.
        List<String> exact = allPaths.stream()
                .filter(p -> matches(p, target, true))
                .sorted()
                .toList();
        List<String> candidates = exact.isEmpty()
                ? allPaths.stream().filter(p -> matches(p, target, false)).sorted().toList()
                : exact;
        LinkState state = switch (candidates.size()) {
            case 0 -> LinkState.DEAD;
            case 1 -> LinkState.RESOLVED;
            default -> LinkState.AMBIGUOUS;
        };
        return new ResolvedLink(link, state, candidates);
    }

    private static boolean matches(String path, String target, boolean wholePath) {
        String p = normalise(path);
        for (String candidate : new String[] {p, stripMd(p)}) {
            if (candidate.equals(target)) {
                return true;
            }
            if (!wholePath && candidate.endsWith("/" + target)) {
                return true;
            }
        }
        return false;
    }

    private static String normalise(String value) {
        String v = Normalizer.normalize(value, Normalizer.Form.NFC).replace('\\', '/').strip().toLowerCase(Locale.ROOT);
        return v.startsWith("/") ? v.substring(1) : v;
    }

    private static String stripMd(String path) {
        return path.endsWith(".md") ? path.substring(0, path.length() - 3) : path;
    }
}
