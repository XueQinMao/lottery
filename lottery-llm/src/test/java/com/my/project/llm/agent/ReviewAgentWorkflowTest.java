package com.my.project.llm.agent;

import com.alibaba.cloud.ai.graph.RunnableConfig;
import com.alibaba.cloud.ai.graph.checkpoint.savers.MemorySaver;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.my.project.llm.agent.config.LotteryAgentConfiguration;
import com.my.project.llm.agent.dto.AgentRunRequest;
import com.my.project.llm.agent.dto.ReviewEvidence;
import com.my.project.llm.agent.port.ReviewEvidenceSource;
import com.my.project.llm.agent.workflow.ReviewAgentWorkflow;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class ReviewAgentWorkflowTest {
    private static final ReviewEvidence SNAPSHOT = new ReviewEvidence("2026137", 12, 5, List.of(1, 2, 3, 4, 5, 6),
        List.of(new ReviewEvidence.Feature("blueDelta", "两期差值", "7", List.of("7", "-3"),
            "MAIN_HIT", "2026136", null)),
        List.of(new ReviewEvidence.Recommendation("recommendation-1", null, List.of(8), List.of(12, 15), false, true)), false);

    @Test
    void invokesToolsAgainstOnePinnedSnapshotAndReturnsOnlyIssuedEvidence() throws Exception {
        var source = mock(ReviewEvidenceSource.class);
        when(source.load(null)).thenReturn(SNAPSHOT);
        var calls = new AtomicInteger();
        ChatModel model = prompt -> {
            if (calls.getAndIncrement() == 0) {
                return response(AssistantMessage.builder().content("").toolCalls(List.of(
                    new AssistantMessage.ToolCall("1", "function", "read_draw", "{}"),
                    new AssistantMessage.ToolCall("2", "function", "read_feature", "{\"code\":\"blueDelta\"}"),
                    new AssistantMessage.ToolCall("3", "function", "read_recommendations", "{}"))).build());
            }
            assertThat(prompt.getInstructions().toString()).contains("MAIN_HIT", "compoundCovered", "记录缺失");
            return response(new AssistantMessage("""
                {"answer":"2026137蓝球差值7，主推命中。单式未覆盖，复式已覆盖。[draw][feature-blueDelta][recommendations]",
                "evidenceIds":["draw","feature-blueDelta","recommendations"]}
                """));
        };
        var saver = new MemorySaver();
        var workflow = new ReviewAgentWorkflow(source, model, new ObjectMapper().findAndRegisterModules(), 4, saver);
        var phases = new ArrayList<String>();
        var answer = workflow.run("case-1", new AgentRunRequest("最近一期蓝球差值命中了吗", null), phases::add);

        assertThat(answer.period()).isEqualTo("2026137");
        assertThat(answer.evidence()).hasSize(3).allSatisfy(link -> assertThat(link.path()).endsWith("period=2026137"));
        assertThat(calls).hasValue(2);
        assertThat(phases).hasSize(2);
        verify(source, times(1)).load(null);

        var workflowState = saver.get(RunnableConfig.builder().threadId("case-1").build()).orElseThrow().getState();
        assertThat(workflowState).containsKeys("snapshot", "result");
        var agentState = saver.get(RunnableConfig.builder().threadId("lottery_review:case-1").build())
            .orElseThrow().getState();
        assertThat(agentState.get("messages").toString()).contains("最近一期蓝球差值命中了吗", "read_draw", "主推命中");
    }

    @Test
    void rejectsInventedEvidenceAndLimitsModelLoops() {
        ReviewEvidenceSource source = ignored -> SNAPSHOT;
        ChatModel invented = ignored -> response(new AssistantMessage("{\"answer\":\"answer\",\"evidenceIds\":[\"invented\"]}"));
        var workflow = new ReviewAgentWorkflow(source, invented, new ObjectMapper(), 2, new MemorySaver());
        assertThrows(Exception.class, () -> workflow.run("bad-citation", new AgentRunRequest("复盘", null), ignored -> { }));

        var calls = new AtomicInteger();
        ChatModel looping = ignored -> {
            calls.incrementAndGet();
            return response(AssistantMessage.builder().content("").toolCalls(List.of(
                new AssistantMessage.ToolCall("tool-" + calls.get(), "function", "read_draw", "{}"))).build());
        };
        var bounded = new ReviewAgentWorkflow(source, looping, new ObjectMapper(), 2, new MemorySaver());
        assertThrows(Exception.class, () -> bounded.run("loop", new AgentRunRequest("复盘", null), ignored -> { }));
        assertThat(calls.get()).isLessThanOrEqualTo(2);
    }

    @Test
    void disabledConfigurationNeedsNoNewCredentialsOrPorts() {
        new ApplicationContextRunner().withUserConfiguration(LotteryAgentConfiguration.class).run(context -> {
            assertThat(context).hasNotFailed().doesNotHaveBean(ReviewAgentWorkflow.class)
                .doesNotHaveBean("lotteryAgentHttpClient");
        });
    }

    @Test
    void validatesPeriodReferencesAtTheRequestBoundary() {
        assertThat(new AgentRunRequest("复盘2026137蓝球", null).period()).isEqualTo("2026137");
        assertThrows(IllegalArgumentException.class, () -> new AgentRunRequest("复盘2026136", "2026137"));
        assertThrows(IllegalArgumentException.class, () -> new AgentRunRequest("比较2026136和2026137", null));
        assertThrows(IllegalArgumentException.class, () -> new AgentRunRequest("复盘2026000", null));
    }

    @Test
    void rejectsAnswerTextThatCitesEvidenceOutsideTheDeclaredSources() {
        var calls = new AtomicInteger();
        ChatModel model = ignored -> calls.getAndIncrement() == 0
            ? response(AssistantMessage.builder().content("").toolCalls(List.of(
                new AssistantMessage.ToolCall("1", "function", "read_draw", "{}"))).build())
            : response(new AssistantMessage("{\"answer\":\"结论[invented]\",\"evidenceIds\":[\"draw\"]}"));
        var workflow = new ReviewAgentWorkflow(ignored -> SNAPSHOT, model, new ObjectMapper(), 3, new MemorySaver());
        assertThrows(Exception.class, () -> workflow.run("text-citation", new AgentRunRequest("复盘", null), ignored -> { }));
    }

    private static ChatResponse response(AssistantMessage message) {
        return new ChatResponse(List.of(new Generation(message)));
    }
}
