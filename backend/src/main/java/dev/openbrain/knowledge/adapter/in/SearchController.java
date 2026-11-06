package dev.openbrain.knowledge.adapter.in;

import dev.openbrain.identity.AccessScope;
import dev.openbrain.knowledge.application.SearchKnowledge;
import dev.openbrain.knowledge.application.SearchHit;
import dev.openbrain.knowledge.application.SearchQuery;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Search endpoint; AccessScope is supplied by the authenticated request resolver. */
@RestController
@RequestMapping("/api/search")
class SearchController {
    private final SearchKnowledge search;

    SearchController(SearchKnowledge search) { this.search = search; }

    @GetMapping
    List<SearchHit> search(AccessScope scope, @RequestParam(name = "q", defaultValue = "") String query) {
        return search.search(scope, new SearchQuery(query, java.util.Set.of(), List.of(), java.util.Set.of(), 20, 0));
    }
}
