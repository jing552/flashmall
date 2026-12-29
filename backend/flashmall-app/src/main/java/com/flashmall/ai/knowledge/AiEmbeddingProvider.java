package com.flashmall.ai.knowledge;

public interface AiEmbeddingProvider {

    String type();

    int dimensions();

    String model();

    float[] embed(String text);
}
