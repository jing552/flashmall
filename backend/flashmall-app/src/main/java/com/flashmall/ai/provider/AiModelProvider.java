package com.flashmall.ai.provider;

import io.agentscope.core.model.Model;

/**
 * Extension point for model vendors. New providers only need to implement this interface and
 * return an AgentScope {@link Model}; business code never depends on vendor SDK types.
 */
public interface AiModelProvider {

    String type();

    Model createModel(AiModelConfig config, boolean streaming);
}
