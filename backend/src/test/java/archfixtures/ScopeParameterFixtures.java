package archfixtures;

import dev.openbrain.identity.AccessScope;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Controllers for ArchitectureTest's scope-parameter rule. Outside {@code dev.openbrain}, so neither the analysed
 * application classes nor Spring's component scan see them.
 */
public final class ScopeParameterFixtures {

    private ScopeParameterFixtures() {}

    @RestController
    public static class BodyBound {
        @PostMapping("/fixture/body")
        public String body(@RequestBody AccessScope scope) {
            return scope.toString();
        }
    }

    @Controller
    public static class ModelBound {
        @GetMapping("/fixture/model")
        public String model(@ModelAttribute AccessScope scope) {
            return scope.toString();
        }
    }

    @RestController
    public static class ParamBound {
        @GetMapping("/fixture/param")
        public String param(@RequestParam("scope") AccessScope scope) {
            return scope.toString();
        }
    }

    @RestController
    public static class Resolved {
        @GetMapping("/fixture/resolved")
        public String resolved(AccessScope scope) {
            return scope.toString();
        }
    }
}
