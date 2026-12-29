package com.flashmall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.flashmall.ai.agent.AiContextCompactionMiddleware;
import com.flashmall.ai.config.AiProperties;
import com.flashmall.ai.provider.AiModelResolver;
import com.flashmall.ai.service.AiConversationService;
import com.flashmall.ai.store.AiStore;
import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.message.ContentBlock;
import io.agentscope.core.message.Msg;
import io.agentscope.core.message.MsgRole;
import io.agentscope.core.message.TextBlock;
import io.agentscope.core.message.ToolResultBlock;
import io.agentscope.core.middleware.ModelCallInput;
import io.agentscope.core.model.GenerateOptions;
import io.agentscope.core.model.Model;
import io.agentscope.core.state.AgentState;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;

class AiContextCompactionMiddlewareTest {

    @Test
    void replacesEarliestToolResultsWithPlaceholderBeforeSummarizing() {
        AiProperties properties = new AiProperties(true, "mock", "http://localhost", "key", "model",
                200, 1000, 800, 6, Duration.ofMinutes(5), 30000L, 10, 200,
                true, 0.5, 0.4, 2, 1, 100, Duration.ofSeconds(60));
        AiContextCompactionMiddleware middleware = new AiContextCompactionMiddleware(
                properties, mock(AiModelResolver.class), mock(AiConversationService.class),
                mock(AiStore.class), new SimpleMeterRegistry());

        String largeToolOutput = "tool-output-".repeat(40);
        Msg firstUser = Msg.builder().name("user").role(MsgRole.USER).textContent("old question").build();
        ToolResultBlock toolResult = new ToolResultBlock("call-1", "search_products",
                List.of(TextBlock.builder().text(largeToolOutput).build()), Map.of());
        Msg toolMessage = Msg.builder().name("tool").role(MsgRole.TOOL)
                .content(List.of((ContentBlock) toolResult)).build();
        Msg recentUser = Msg.builder().name("user").role(MsgRole.USER).textContent("recent question").build();
        List<Msg> context = new ArrayList<>(List.of(firstUser, toolMessage, recentUser));
        AgentState state = AgentState.builder().sessionId("s1").userId("u1").context(context).build();
        RuntimeContext runtimeContext = RuntimeContext.builder()
                .sessionId("s1").userId("u1").agentState(state).build();

        Model model = mock(Model.class);
        ModelCallInput input = new ModelCallInput(new ArrayList<>(context), List.of(),
                GenerateOptions.builder().build(), model);
        AtomicReference<ModelCallInput> captured = new AtomicReference<>();
        middleware.onModelCall(null, runtimeContext, input, next -> {
            captured.set(next);
            return Flux.empty();
        }).collectList().block();

        assertThat(captured.get()).isNotNull();
        String rebuilt = describe(captured.get().messages());
        assertThat(rebuilt).contains("[历史工具结果已压缩：search_products");
        assertThat(rebuilt).doesNotContain(largeToolOutput);
        assertThat(rebuilt).contains("recent question");
        ToolResultBlock replacedBlock = (ToolResultBlock) state.getContext().get(1).getContent().get(0);
        assertThat(((TextBlock) replacedBlock.getOutput().get(0)).getText())
                .startsWith("[历史工具结果已压缩：search_products");
    }

    private static String describe(List<Msg> messages) {
        StringBuilder sb = new StringBuilder();
        for (Msg msg : messages) {
            if (msg.getContent() == null) {
                continue;
            }
            for (ContentBlock block : msg.getContent()) {
                if (block instanceof TextBlock text) {
                    sb.append(text.getText());
                } else if (block instanceof ToolResultBlock result && result.getOutput() != null) {
                    for (ContentBlock out : result.getOutput()) {
                        if (out instanceof TextBlock text) {
                            sb.append(text.getText());
                        }
                    }
                }
            }
        }
        return sb.toString();
    }
}
