package dev.openbrain.context.adapter.in;

import dev.openbrain.context.application.CircleService;
import dev.openbrain.context.application.CircleService.ItemInput;
import dev.openbrain.context.application.CircleView;
import dev.openbrain.context.domain.CircleRules;
import dev.openbrain.identity.CurrentUser;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/context/circles")
class CircleController {
    private final CircleService circles;

    CircleController(CircleService circles) { this.circles = circles; }

    record ItemJson(String type, String name, boolean active, boolean requiresAuth, @Nullable String payload) {
        ItemInput toInput() {
            return new ItemInput(type, name, active, requiresAuth, payload);
        }
    }

    record CircleRequest(String name, @Nullable String description, @Nullable String visibility,
            @Nullable List<ItemJson> items) {
        List<ItemInput> itemInputs() {
            return items == null ? List.of() : items.stream().map(ItemJson::toInput).toList();
        }
    }

    record CircleJson(long id, String name, @Nullable String description, String visibility, boolean owned,
            List<CircleView.ItemView> items) {}

    @GetMapping
    List<CircleJson> list(CurrentUser user) {
        return circles.listOwn(user.id()).stream().map(c -> json(c, user)).toList();
    }

    @PostMapping
    ResponseEntity<?> create(@RequestBody CircleRequest request, CurrentUser user) {
        long id = circles.create(user.id(), request.name(), request.description(), request.visibility(),
                request.itemInputs());
        return ResponseEntity.status(201).body(new IdJson(id));
    }

    @GetMapping("/{id}")
    ResponseEntity<?> get(@PathVariable long id, CurrentUser user) {
        return circles.get(id, user.id())
                .<ResponseEntity<?>>map(c -> ResponseEntity.ok(json(c, user)))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PutMapping("/{id}")
    ResponseEntity<?> replace(@PathVariable long id, @RequestBody CircleRequest request, CurrentUser user) {
        boolean changed = circles.replace(id, user.id(), request.name(), request.description(),
                request.visibility(), request.itemInputs());
        return changed ? ResponseEntity.noContent().build() : ResponseEntity.notFound().build();
    }

    @DeleteMapping("/{id}")
    ResponseEntity<Void> delete(@PathVariable long id, CurrentUser user) {
        return circles.delete(id, user.id()) ? ResponseEntity.noContent().build()
                : ResponseEntity.notFound().build();
    }

    @ExceptionHandler(CircleRules.InvalidCircle.class)
    ResponseEntity<String> invalid(CircleRules.InvalidCircle invalid) {
        return ResponseEntity.badRequest().body(invalid.getMessage());
    }

    record IdJson(long id) {}

    private static CircleJson json(CircleView c, CurrentUser user) {
        return new CircleJson(c.id(), c.name(), c.description(), c.visibility(),
                c.owner().equals(user.id()), c.items());
    }

}
