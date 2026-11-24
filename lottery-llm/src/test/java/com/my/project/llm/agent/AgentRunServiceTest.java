package com.my.project.llm.agent;

import com.my.project.llm.agent.config.AgentProperties;
import com.my.project.llm.agent.dto.AgentResult;
import com.my.project.llm.agent.dto.AgentRunRequest;
import com.my.project.llm.agent.runtime.AgentRun;
import com.my.project.llm.agent.runtime.AgentRunService;
import com.my.project.llm.agent.workflow.ReviewAgentWorkflow;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class AgentRunServiceTest {
    @Test
    void boundsQueueAndKeepsCancellationTerminal() throws Exception {
        var workflow = mock(ReviewAgentWorkflow.class);
        var entered = new CountDownLatch(1);
        when(workflow.run(anyString(), any(), any())).thenAnswer(invocation -> {
            entered.countDown();
            new CountDownLatch(1).await(5, TimeUnit.SECONDS);
            return new AgentResult("2026137", "late result", List.of());
        });
        var properties = new AgentProperties();
        properties.setConcurrency(1);
        properties.setQueueCapacity(1);
        try (var runs = new AgentRunService(workflow, properties)) {
            var request = new AgentRunRequest("复盘蓝球", null);
            var first = runs.submit(request);
            assertThat(entered.await(2, TimeUnit.SECONDS)).isTrue();
            var queued = runs.submit(request);
            assertThrows(RejectedExecutionException.class, () -> runs.submit(request));
            assertThat(runs.cancel(queued.id()).status()).isEqualTo(AgentRun.Status.CANCELLED);
            assertThat(runs.cancel(first.id()).status()).isEqualTo(AgentRun.Status.CANCELLED);
            var events = runs.events(first.id(), 1).collectList().block(Duration.ofSeconds(2));
            assertThat(events).extracting(AgentRun.Event::type).contains("CANCELLED").doesNotContain("COMPLETED");
        }
    }

    @Test
    void timedOutRunsCannotBeOverwrittenByLateModelResults() throws Exception {
        var workflow = mock(ReviewAgentWorkflow.class);
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        when(workflow.run(anyString(), any(), any())).thenAnswer(invocation -> {
            entered.countDown();
            try {
                release.await(2, TimeUnit.SECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            return new AgentResult("2026137", "late", List.of());
        });
        var properties = new AgentProperties();
        properties.setRunTimeout(Duration.ofMillis(150));
        try (var runs = new AgentRunService(workflow, properties)) {
            var run = runs.submit(new AgentRunRequest("复盘", null));
            assertThat(entered.await(1, TimeUnit.SECONDS)).isTrue();
            var events = runs.events(run.id(), 0).collectList().block(Duration.ofSeconds(2));
            release.countDown();
            assertThat(events).last().extracting(AgentRun.Event::type).isEqualTo("TIMED_OUT");
            assertThat(runs.find(run.id()).status()).isEqualTo(AgentRun.Status.TIMED_OUT);
            assertThat(runs.find(run.id()).result()).isNull();
        }
    }
}
