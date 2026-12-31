package dev.openbrain.platform.ai;

import java.util.List;

public interface EmbeddingGateway {
    List<float[]> embed(List<String> texts);
}
