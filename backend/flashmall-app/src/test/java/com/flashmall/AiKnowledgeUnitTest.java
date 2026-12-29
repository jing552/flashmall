package com.flashmall;

import static org.assertj.core.api.Assertions.assertThat;

import com.flashmall.ai.knowledge.AiKnowledgeChunker;
import com.flashmall.ai.knowledge.AiKnowledgeProperties;
import com.flashmall.ai.knowledge.MockAiEmbeddingProvider;
import java.util.List;
import org.junit.jupiter.api.Test;

class AiKnowledgeUnitTest {

    @Test
    void mockEmbeddingIsDeterministicAndChunkerSplitsLongText() {
        AiKnowledgeProperties properties = new AiKnowledgeProperties(
                true, "mock", 512, 5, 0.08, 50, 10, 200,
                "text-embedding-v4", "", "", 20);
        MockAiEmbeddingProvider provider = new MockAiEmbeddingProvider(properties);

        float[] first = provider.embed("平台售后规则：七天无理由退货");
        float[] same = provider.embed("平台售后规则：七天无理由退货");
        float[] other = provider.embed("生鲜商品破损请在签收后24小时内联系商家");
        assertThat(first).hasSize(512).containsExactly(same);
        assertThat(cosine(first, first)).isCloseTo(1.0, org.assertj.core.data.Offset.offset(0.0001));
        assertThat(cosine(first, same)).isEqualTo(1.0);
        assertThat(cosine(first, other)).isLessThan(1.0);

        String longText = "第一段规则说明。\n".repeat(20);
        List<String> chunks = AiKnowledgeChunker.split(longText, 50, 10);
        assertThat(chunks.size()).isGreaterThan(1);
        assertThat(chunks).allSatisfy(chunk -> assertThat(chunk.length()).isLessThanOrEqualTo(50));
        assertThat(AiKnowledgeChunker.split("短文本", 50, 10)).containsExactly("短文本");
    }

    private static double cosine(float[] left, float[] right) {
        double dot = 0;
        double leftNorm = 0;
        double rightNorm = 0;
        for (int i = 0; i < left.length; i++) {
            dot += left[i] * right[i];
            leftNorm += left[i] * left[i];
            rightNorm += right[i] * right[i];
        }
        if (leftNorm == 0 || rightNorm == 0) {
            return 0;
        }
        return dot / (Math.sqrt(leftNorm) * Math.sqrt(rightNorm));
    }
}
