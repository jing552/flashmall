package com.flashmall.aipoc;

import io.agentscope.core.ReActAgent;
import io.agentscope.core.model.Model;
import io.agentscope.core.permission.PermissionBehavior;
import io.agentscope.core.permission.PermissionContextState;
import io.agentscope.core.permission.PermissionMode;
import io.agentscope.core.permission.PermissionRule;
import io.agentscope.core.state.AgentStateStore;
import io.agentscope.core.tool.Toolkit;
import io.agentscope.extensions.model.openai.OpenAIChatModel;
import io.agentscope.extensions.model.openai.compat.deepseek.DeepSeekFormatter;
import io.agentscope.extensions.mysql.state.MysqlAgentStateStore;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

@Configuration
public class PocAgentConfig {

    private static final Logger log = LoggerFactory.getLogger(PocAgentConfig.class);

    @Bean
    public AgentStateStore agentStateStore(DataSource dataSource, PocStateProperties properties) {
        JdbcTemplate jdbcTemplate = new JdbcTemplate(dataSource);
        String table = properties.table();
        if (!table.matches("[a-zA-Z_][a-zA-Z0-9_]*")) {
            throw new IllegalArgumentException("Invalid poc.state.table: " + table);
        }
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS %s (
                    session_id VARCHAR(255) NOT NULL,
                    state_key VARCHAR(255) NOT NULL,
                    item_index INT NOT NULL DEFAULT 0,
                    state_data LONGTEXT NOT NULL,
                    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
                    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
                    PRIMARY KEY (session_id, state_key, item_index)
                ) DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci
                """.formatted(table));
        log.info("AgentScope PoC MySQL state store ready: database={}, table={}",
                properties.database(), table);
        return new MysqlAgentStateStore(dataSource, properties.database(), table, false);
    }

    @Bean
    public Model deepSeekPocModel(DeepSeekProperties properties) {
        if (properties.apiKey() == null || properties.apiKey().isBlank()) {
            log.warn("DEEPSEEK_API_KEY is not configured; PoC model calls will fail and hit fallback");
        }
        return OpenAIChatModel.builder()
                .apiKey(properties.apiKey() == null ? "" : properties.apiKey())
                .baseUrl(properties.baseUrl())
                .modelName(properties.model())
                .stream(true)
                .formatter(new DeepSeekFormatter())
                .build();
    }

    @Bean
    public ReActAgent pocAgent(Model deepSeekPocModel, PocTools tools, AgentStateStore agentStateStore) {
        Toolkit toolkit = new Toolkit();
        toolkit.registerTool(tools);

        PermissionContextState permissionContext = PermissionContextState.builder()
                .mode(PermissionMode.DEFAULT)
                .addAllowRule("query_points",
                        new PermissionRule("query_points", null, PermissionBehavior.ALLOW, "poc-policy"))
                .addAskRule("add_to_cart",
                        new PermissionRule("add_to_cart", null, PermissionBehavior.ASK, "poc-policy"))
                .build();

        return ReActAgent.builder()
                .name("flashmall-ai-poc")
                .sysPrompt("""
                        你是 FlashMall AI 客服 PoC 助手。
                        需要查询积分时调用 query_points；需要把商品加入购物车时调用 add_to_cart。
                        只读工具可直接调用；写操作 add_to_cart 必须等待用户确认后系统才会执行。
                        不要声称未实际执行的操作已经完成。回答使用中文，简洁准确。
                        """)
                .model(deepSeekPocModel)
                .toolkit(toolkit)
                .stateStore(agentStateStore)
                .permissionContext(permissionContext)
                .maxIters(6)
                .maxRetries(1)
                .build();
    }
}
