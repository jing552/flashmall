package com.flashmall.aipoc;

import io.agentscope.core.tool.Tool;
import io.agentscope.core.tool.ToolParam;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class PocTools {

    private static final Logger log = LoggerFactory.getLogger(PocTools.class);

    private final List<String> addedCartActions = new CopyOnWriteArrayList<>();

    @Tool(
            name = "query_points",
            description = "查询当前登录用户的积分余额。只读操作，可直接调用。",
            readOnly = true,
            concurrencySafe = true)
    public String queryPoints(UserContext userContext) {
        String userId = userContext == null ? "anonymous" : userContext.userId();
        log.info("PoC tool query_points called for user {}", userId);
        return "用户 " + userId + " 当前积分余额为 1280 分。";
    }

    @Tool(
            name = "add_to_cart",
            description = "将指定商品及数量加入当前用户购物车。写操作，需要用户确认后才会执行。",
            readOnly = false,
            concurrencySafe = true)
    public String addToCart(
            @ToolParam(name = "productName", description = "商品名称") String productName,
            @ToolParam(name = "quantity", description = "购买数量，1-99") int quantity,
            UserContext userContext) {
        String userId = userContext == null ? "anonymous" : userContext.userId();
        String action = userId + ":" + productName + "x" + quantity;
        addedCartActions.add(action);
        log.info("PoC tool add_to_cart executed: {}", action);
        return "已加入购物车：" + productName + " x " + quantity + "。";
    }

    public List<String> addedCartActions() {
        return List.copyOf(addedCartActions);
    }
}
