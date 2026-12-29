package com.flashmall.ai.knowledge;

import java.util.Locale;
import org.springframework.stereotype.Component;

@Component
public class MockAiEmbeddingProvider implements AiEmbeddingProvider {

    private static final String STOP_CHARS =
            "的了吗呢啊吧呀哦嗯是在有和与及或请问怎么如何哪些哪个可以能帮我你他她它们这那就都也还把被给对从到为以于之其";

    private final int dimensions;

    public MockAiEmbeddingProvider(AiKnowledgeProperties properties) {
        this.dimensions = properties.embeddingDimensions();
    }

    @Override
    public String type() {
        return "mock";
    }

    @Override
    public int dimensions() {
        return dimensions;
    }

    @Override
    public String model() {
        return "mock-hash-embedding";
    }

    @Override
    public float[] embed(String text) {
        float[] vector = new float[dimensions];
        if (text == null || text.isBlank()) {
            return vector;
        }
        String value = text.toLowerCase(Locale.ROOT);
        int index = 0;
        while (index < value.length()) {
            char current = value.charAt(index);
            if (isHan(current)) {
                int start = index;
                while (index < value.length() && isHan(value.charAt(index))) {
                    index++;
                }
                addHanFeatures(vector, value.substring(start, index));
            } else if (Character.isLetterOrDigit(current)) {
                int start = index;
                while (index < value.length()
                        && Character.isLetterOrDigit(value.charAt(index))
                        && !isHan(value.charAt(index))) {
                    index++;
                }
                String word = value.substring(start, index);
                if (word.length() >= 2) {
                    addFeature(vector, "w:" + word);
                }
            } else {
                index++;
            }
        }
        double norm = 0;
        for (float item : vector) {
            norm += item * item;
        }
        if (norm > 0) {
            float scale = (float) (1.0 / Math.sqrt(norm));
            for (int i = 0; i < vector.length; i++) {
                vector[i] *= scale;
            }
        }
        return vector;
    }

    private void addHanFeatures(float[] vector, String run) {
        for (int i = 0; i < run.length(); i++) {
            char current = run.charAt(i);
            if (STOP_CHARS.indexOf(current) < 0) {
                addFeature(vector, "u:" + current);
            }
            if (i + 1 < run.length()) {
                char next = run.charAt(i + 1);
                if (STOP_CHARS.indexOf(current) < 0 || STOP_CHARS.indexOf(next) < 0) {
                    addFeature(vector, "b:" + current + next);
                }
            }
        }
    }

    private void addFeature(float[] vector, String feature) {
        int hash = feature.hashCode();
        vector[Math.floorMod(hash, dimensions)] += 1f;
    }

    private static boolean isHan(char value) {
        return Character.UnicodeScript.of(value) == Character.UnicodeScript.HAN;
    }
}
