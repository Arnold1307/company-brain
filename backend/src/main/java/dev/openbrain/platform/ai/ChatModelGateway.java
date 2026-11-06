package dev.openbrain.platform.ai;

import java.util.List;
import java.util.Map;
import reactor.core.publisher.Flux;

public interface ChatModelGateway {
    <T> T structured(PromptRef prompt, Map<String, Object> vars, Class<T> type);
    Flux<String> stream(PromptRef prompt, List<ChatTurn> turns);
}
