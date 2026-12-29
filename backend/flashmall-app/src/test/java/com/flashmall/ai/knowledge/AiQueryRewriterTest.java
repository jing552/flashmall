package com.flashmall.ai.knowledge;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class AiQueryRewriterTest {

    @Test
    void rewritesColloquialQuestionsAndScoresKeywords() {
        AiQueryRewriter.RewriteResult result = AiQueryRewriter.rewrite("请问七天无理由怎么退？");
        assertThat(result.rewritten()).startsWith("七天无理由怎么退");
        assertThat(result.rewritten()).contains("七天无理由退货");
        assertThat(result.rewritten()).contains("无理由退货");

        assertThat(AiQueryRewriter.rewrite("生鲜商品破损怎么办！").rewritten()).contains("破损");
        assertThat(AiQueryRewriter.rewrite("  积分怎么获得吗 ").rewritten()).doesNotEndWith("吗");

        double matched = AiKnowledgeScorer.keywordScore(
                "七天无理由退货规则", "通用七天无理由退货规则模板", "收到商品 7 天内可申请退货");
        double unrelated = AiKnowledgeScorer.keywordScore(
                "七天无理由退货规则", "数码家电质保售后规则模板", "数码商品出现性能故障可换货");
        assertThat(matched).isGreaterThan(0.5);
        assertThat(matched).isGreaterThan(unrelated);
        assertThat(AiKnowledgeScorer.keywordScore("🦄🦄", "任意标题", "任意内容")).isZero();
    }
}
