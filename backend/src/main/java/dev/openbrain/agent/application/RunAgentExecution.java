package dev.openbrain.agent.application;

import dev.openbrain.agent.application.port.AgentRepository;
import dev.openbrain.agent.application.port.AgentRepository.PendingRun;
import dev.openbrain.agent.domain.AgentStep;
import dev.openbrain.assistant.application.AnswerResult;
import dev.openbrain.assistant.application.AskQuestion;
import dev.openbrain.assistant.application.ChatId;
import dev.openbrain.assistant.application.PageRef;
import dev.openbrain.assistant.application.port.ChatRepository;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.identity.AccessScopeResolver;
import dev.openbrain.identity.CurrentUser;
import dev.openbrain.identity.Role;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

/**
 * Executes one agent run. Every step is a question answered exactly as the chat answers it, with the owner's access
 * scope: a source the owner may not read is dropped from the step before the question is asked, and the answer
 * builder filters again. A failing step ends the run as FAILED; the job is not retried, so no answer is produced twice.
 * A run that is already RUNNING when its job starts was cut off by a restart and ends as FAILED for the same reason.
 * The agent's runtime limit is checked before each step; a single step is bounded by the chat timeout.
 */
@Service
public class RunAgentExecution {
    public static final String JOB_TYPE = "agent-run";
    static final String INTERRUPTED = "Lauf durch einen Neustart unterbrochen";

    public record Job(long executionId) {}

    record StepResult(int step, String answer, int citations) {}

    private final AgentRepository agents;
    private final AccessScopeResolver scopes;
    private final ChatRepository chats;
    private final AskQuestion ask;
    private final JsonMapper json;
    private final Clock clock;

    public RunAgentExecution(AgentRepository agents, AccessScopeResolver scopes, ChatRepository chats, AskQuestion ask,
            JsonMapper json, Clock clock) {
        this.agents = agents;
        this.scopes = scopes;
        this.chats = chats;
        this.ask = ask;
        this.json = json;
        this.clock = clock;
    }

    public void run(long executionId) {
        Optional<PendingRun> found = agents.findRun(executionId);
        if (found.isEmpty()) return;
        PendingRun run = found.get();
        if (run.status().equals("RUNNING")) {
            agents.finish(executionId, "FAILED", null, "[]", INTERRUPTED);
            return;
        }
        if (!run.status().equals("PENDING")) return;
        agents.markRunning(executionId);
        Instant deadline = clock.instant().plus(Duration.ofMinutes(run.maxRuntimeMin()));
        // Only the id is used on the answer path, which records the chat message under this owner.
        CurrentUser user = new CurrentUser(run.owner(), "", "", Role.USER);
        List<StepResult> results = new ArrayList<>();
        String output = "";
        try {
            // Fails without a usable GitLab connection; inside the try so the run ends as FAILED, not RUNNING forever.
            AccessScope scope = scopes.resolve(run.owner());
            int index = 0;
            for (AgentStep step : run.steps()) {
                if (!clock.instant().isBefore(deadline)) {
                    agents.finish(executionId, "FAILED", output, json.writeValueAsString(results),
                            "Laufzeitgrenze von " + run.maxRuntimeMin() + " Minuten erreicht");
                    return;
                }
                index++;
                Set<SourceId> readable = step.sources() == null ? Set.of() : step.sources().stream()
                        .map(SourceId::new).filter(scope::canRead).collect(Collectors.toUnmodifiableSet());
                ChatId chat = chats.create(run.owner());
                AnswerResult answer = ask.answer(user, scope, chat, question(step, run.input()),
                        Objects.requireNonNull(step.mode()), readable, PageRef.none(), List.of());
                results.add(new StepResult(index, answer.text(), answer.citations().size()));
                output = answer.text();
            }
            agents.finish(executionId, "SUCCEEDED", output, json.writeValueAsString(results), null);
        } catch (RuntimeException failure) {
            // Only the exception type is stored: messages may echo prompts or upstream details.
            agents.finish(executionId, "FAILED", output, json.writeValueAsString(results),
                    "Lauf fehlgeschlagen (" + failure.getClass().getSimpleName() + ")");
        }
    }

    private static String question(AgentStep step, @Nullable String input) {
        String prompt = step.prompt() == null ? "" : step.prompt();
        return input == null ? prompt : prompt + "\n\nEingabe:\n" + input;
    }
}
