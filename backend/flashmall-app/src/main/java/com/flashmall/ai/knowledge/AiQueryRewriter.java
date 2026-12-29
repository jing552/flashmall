package com.flashmall.ai.knowledge;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Lightweight rule-based query normalization/expansion for knowledge retrieval.
 * Keeps latency low and avoids an extra model call on every tool invocation.
 */
final class AiQueryRewriter {

    private static final List<String> LEADING_PREFIXES = List.of(
            "请问一下", "请问", "你好", "您好", "帮我查一下", "帮我看看", "帮我查", "我想问一下", "想问一下", "麻烦问一下");

    private static final List<String[]> EXPANSIONS = List.of(
            new String[]{"七天无理由", "7天无理由", "七天无理由退货 无理由退货 售后"},
            new String[]{"7天无理由", "七天无理由", "七天无理由退货 无理由退货 售后"},
            new String[]{"退货运费", "运费谁出", "退货运费 运费承担 售后"},
            new String[]{"多久到", "几天到", "物流 配送时效 发货"},
            new String[]{"破损", "坏了", "烂了", "破损 损坏 签收 售后"},
            new String[]{"积分怎么", "怎么获得积分", "积分 获取 规则 签到 优惠券"},
            new String[]{"优惠券", "券", "优惠券 叠加 使用 结算"},
            new String[]{"自动取消", "多久取消", "待支付 超时 自动取消"},
            new String[]{"多久发货", "什么时候发货", "发货 48小时 物流"},
            new String[]{"质保", "保修", "质保 换货 维修 数码 家电"},
            new String[]{"生鲜", "水果", "生鲜 签收 24小时 破损 凭证"},
            new String[]{"定制", "定做", "定制 不支持七天无理由 售后"},
            new String[]{"凭证", "图片", "凭证 图片 拍照 审核"},
            new String[]{"物流", "快递", "物流 发货 订单"},
            new String[]{"退货", "退款", "退货退款 售后 流程"});

    private AiQueryRewriter() {
    }

    static RewriteResult rewrite(String rawQuery) {
        String original = rawQuery == null ? "" : rawQuery.trim();
        String normalized = original.replaceAll("\\s+", " ");
        boolean stripped = true;
        while (stripped && !normalized.isEmpty()) {
            stripped = false;
            for (String prefix : LEADING_PREFIXES) {
                if (normalized.startsWith(prefix)) {
                    normalized = normalized.substring(prefix.length()).trim();
                    stripped = true;
                    break;
                }
            }
        }
        normalized = normalized.replaceAll("[?？!！。，,；;：:]+$", "").trim();
        normalized = normalized.replaceAll("(吗|呢|呀|啊|吧)$", "").trim();
        String lower = normalized.toLowerCase(Locale.ROOT);

        Set<String> additions = new LinkedHashSet<>();
        if (!lower.isEmpty()) {
            for (String[] rule : EXPANSIONS) {
                if (lower.contains(rule[0]) || lower.contains(rule[1])) {
                    additions.add(rule[2]);
                }
            }
        }
        String rewritten = normalized;
        if (!additions.isEmpty()) {
            rewritten = normalized + " " + String.join(" ", additions);
        }
        return new RewriteResult(original, rewritten, List.copyOf(additions));
    }

    static List<String> terms(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        String lower = text.toLowerCase(Locale.ROOT);
        Set<String> result = new LinkedHashSet<>();
        int index = 0;
        while (index < lower.length()) {
            char current = lower.charAt(index);
            if (isHan(current)) {
                int start = index;
                while (index < lower.length() && isHan(lower.charAt(index))) {
                    index++;
                }
                String run = lower.substring(start, index);
                if (run.length() == 1) {
                    result.add(run);
                } else {
                    for (int i = 0; i + 1 < run.length(); i++) {
                        result.add(run.substring(i, i + 2));
                    }
                }
            } else if (Character.isLetterOrDigit(current)) {
                int start = index;
                while (index < lower.length()
                        && Character.isLetterOrDigit(lower.charAt(index))
                        && !isHan(lower.charAt(index))) {
                    index++;
                }
                String word = lower.substring(start, index);
                if (word.length() >= 2) {
                    result.add(word);
                }
            } else {
                index++;
            }
        }
        return new ArrayList<>(result);
    }

    private static boolean isHan(char value) {
        return Character.UnicodeScript.of(value) == Character.UnicodeScript.HAN;
    }

    record RewriteResult(String original, String rewritten, List<String> expansions) {
    }
}
