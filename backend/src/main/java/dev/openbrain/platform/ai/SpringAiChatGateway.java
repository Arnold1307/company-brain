package dev.openbrain.platform.ai;

import dev.openbrain.catalog.AiSettings;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.Prompt;
import org.jspecify.annotations.Nullable;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import reactor.core.publisher.Flux;
import tools.jackson.databind.json.JsonMapper;

/** Explicitly configured OpenAI-compatible chat model. */
public final class SpringAiChatGateway implements ChatModelGateway {
    private final ChatModel model;
    private final PromptLibrary prompts;
    private final JsonMapper json = JsonMapper.builder().build();

    public SpringAiChatGateway(AiSettings settings, PromptLibrary prompts) {
        this(settings, prompts, null);
    }

    public SpringAiChatGateway(
            AiSettings settings, PromptLibrary prompts, @Nullable OpenBrainGatewayHeaders headers) {
        this.prompts = prompts;
        String modelName = headers == null ? settings.chatModel() : headers.chatModel(settings.chatModel());
        var options = OpenAiChatOptions.builder()
                .baseUrl(settings.baseUrl())
                .apiKey(settings.apiKey())
                .model(modelName)
                .timeout(settings.chatTimeout())
                .maxRetries(0)
                .build();
        var builder = OpenAiChatModel.builder().options(options);
        if (headers != null) {
            builder.httpClientBuilderCustomizer(headers.httpCustomizer());
        }
        this.model = builder.build();
    }

    @Override
    public <T> T structured(PromptRef ref, Map<String, Object> vars, Class<T> type) {
        String text = complete(ref, vars);
        try {
            return json.readValue(text, type);
        } catch (RuntimeException invalid) {
            // The model answered, but not with the requested structure: not an outage, retrying will not help.
            throw new AiInvalidOutputException();
        }
    }

    private String complete(PromptRef ref, Map<String, Object> vars) {
        try {
            PromptLibrary.Rendered rendered = prompts.renderMessages(ref, vars);
            List<Message> messages = new ArrayList<>();
            messages.add(new SystemMessage(rendered.instructions() + "\n\nGib ausschließlich ein JSON-Objekt zurück."));
            if (!rendered.userData().isEmpty()) messages.add(new UserMessage(rendered.userData()));
            var response = model.call(new Prompt(messages));
            var result = response == null ? null : response.getResult();
            var output = result == null ? null : result.getOutput();
            String text = output == null ? null : output.getText();
            if (text == null || text.isBlank()) throw new AiUnavailableException();
            return text;
        } catch (RuntimeException ignored) {
            throw new AiUnavailableException();
        }
    }

    @Override
    public Flux<String> stream(PromptRef ref, List<ChatTurn> turns) {
        List<Message> messages = new ArrayList<>();
        messages.add(new SystemMessage(ref.template()));
        for (ChatTurn turn : turns) {
            messages.add(switch (turn.role()) {
                case "system" -> new SystemMessage(turn.content());
                case "assistant" -> new AssistantMessage(turn.content());
                default -> new UserMessage(turn.content());
            });
        }
        return model.stream(new Prompt(messages)).map(response -> {
                    var result = response == null ? null : response.getResult();
                    var output = result == null ? null : result.getOutput();
                    return output == null ? "" : Objects.requireNonNullElse(output.getText(), "");
                })
                .onErrorMap(e -> new AiUnavailableException());
    }
}
