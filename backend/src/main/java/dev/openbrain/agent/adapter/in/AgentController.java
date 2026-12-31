package dev.openbrain.agent.adapter.in;

import dev.openbrain.agent.application.AgentService;
import dev.openbrain.agent.application.port.AgentRepository.AgentView;
import dev.openbrain.agent.application.port.AgentRepository.CreatedAgent;
import dev.openbrain.agent.domain.AgentRules;
import dev.openbrain.agent.domain.AgentStep;
import dev.openbrain.identity.CurrentUser;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/agents")
class AgentController {
    private final AgentService agents;

    AgentController(AgentService agents) { this.agents = agents; }

    record StepJson(@Nullable String type, @Nullable String prompt, @Nullable String mode,
            @Nullable List<Long> sources) {
        AgentStep toStep() { return new AgentStep(type, prompt, mode, sources); }
    }

    record AgentRequest(String name, @Nullable String description, @Nullable String trigger,
            @Nullable String cronExpression, @Nullable List<StepJson> steps, @Nullable Integer maxRuntimeMin) {}

    record RunRequest(@Nullable String input) {}

    record AgentJson(long id, String name, @Nullable String description, boolean enabled, String trigger,
            @Nullable String cronExpression, List<AgentStep> steps, int maxRuntimeMin,
            @Nullable String webhookPath, boolean hasWebhookSecret) {}

    record IdJson(long id) {}

    record CreatedAgentJson(long id, @Nullable String webhookPath, @Nullable String webhookSecret) {}

    record RotatedWebhookJson(String webhookPath, String webhookSecret) {}

    @GetMapping
    List<AgentJson> list(CurrentUser user) {
        return agents.listOwn(user.id()).stream().map(AgentController::json).toList();
    }

    @PostMapping
    ResponseEntity<?> create(@RequestBody AgentRequest request, CurrentUser user) {
        List<AgentStep> steps = request.steps() == null ? null : request.steps().stream().map(StepJson::toStep).toList();
        CreatedAgent created = agents.createAgent(user.id(), request.name(), request.description(), request.trigger(),
                request.cronExpression(), steps, request.maxRuntimeMin());
        return ResponseEntity.status(201).body(
                new CreatedAgentJson(created.id(), webhookPath(created.webhookToken()), created.webhookSecret()));
    }

    @GetMapping("/{id}")
    ResponseEntity<?> get(@PathVariable long id, CurrentUser user) {
        return agents.get(id, user.id()).<ResponseEntity<?>>map(a -> ResponseEntity.ok(json(a)))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @DeleteMapping("/{id}")
    ResponseEntity<Void> delete(@PathVariable long id, CurrentUser user) {
        return agents.delete(id, user.id()) ? ResponseEntity.noContent().build() : ResponseEntity.notFound().build();
    }

    @PostMapping("/{id}/webhook-secret/rotate")
    ResponseEntity<?> rotateWebhookSecret(@PathVariable long id, CurrentUser user) {
        return agents.rotateWebhookSecret(id, user.id())
                .<ResponseEntity<?>>map(rotated -> ResponseEntity.ok(
                        new RotatedWebhookJson("/hooks/agents/" + rotated.webhookToken(), rotated.webhookSecret())))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PostMapping("/{id}/runs")
    ResponseEntity<?> run(@PathVariable long id, @Nullable @RequestBody RunRequest request, CurrentUser user) {
        String input = request == null ? null : request.input();
        return agents.trigger(id, user.id(), input, "MANUAL")
                .<ResponseEntity<?>>map(executionId -> ResponseEntity.accepted().body(new IdJson(executionId)))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping("/{id}/runs")
    ResponseEntity<?> runs(@PathVariable long id, CurrentUser user) {
        return agents.executions(id, user.id()).<ResponseEntity<?>>map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @ExceptionHandler(AgentRules.InvalidAgent.class)
    ResponseEntity<String> invalid(AgentRules.InvalidAgent invalid) {
        return ResponseEntity.badRequest().body(invalid.getMessage());
    }

    private static AgentJson json(AgentView a) {
        return new AgentJson(a.id(), a.name(), a.description(), a.enabled(), a.trigger(), a.cron(), a.steps(),
                a.maxRuntimeMin(), webhookPath(a.webhookToken()), a.hasWebhookSecret());
    }

    private static @Nullable String webhookPath(@Nullable String token) {
        return token == null || token.isBlank() ? null : "/hooks/agents/" + token;
    }
}
