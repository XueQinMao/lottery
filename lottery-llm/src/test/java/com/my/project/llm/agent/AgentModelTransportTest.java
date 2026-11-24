package com.my.project.llm.agent;

import com.alibaba.cloud.ai.graph.checkpoint.savers.MemorySaver;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.my.project.infrastructure.persistence.entity.LlmCallLog;
import com.my.project.infrastructure.persistence.entity.LlmCallType;
import com.my.project.infrastructure.persistence.repository.LlmCallLogWriter;
import com.my.project.llm.agent.config.AgentProperties;
import com.my.project.llm.agent.config.LotteryAgentConfiguration;
import com.my.project.llm.agent.dto.AgentRunRequest;
import com.my.project.llm.agent.dto.ReviewEvidence;
import com.sun.net.httpserver.HttpServer;
import io.micrometer.observation.ObservationRegistry;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

class AgentModelTransportTest {
    @Test
    void recordsEachModelExchangeIncludingToolResultsAsAgentChat() throws Exception {
        var json = new ObjectMapper().findAndRegisterModules();
        var writer = mock(LlmCallLogWriter.class);
        var requests = new AtomicInteger();
        var secondRequest = new AtomicReference<JsonNode>();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/services/aigc/text-generation/generation", exchange -> {
            var body = json.readTree(exchange.getRequestBody());
            int index = requests.getAndIncrement();
            assertThat(exchange.getRequestHeaders().getFirst("Authorization")).isEqualTo("Bearer agent-test-key");
            assertThat(body.path("parameters").path("enable_thinking").asBoolean()).isFalse();
            if (index > 0) {
                secondRequest.set(body);
            }
            var message = index == 0 ? Map.of("role", "assistant", "content", "", "tool_calls", List.of(
                Map.of("id", "draw-1", "type", "function", "function", Map.of("name", "read_draw", "arguments", "{}"))))
                : Map.of("role", "assistant", "content", "{\"answer\":\"蓝球差值为7。[draw]\",\"evidenceIds\":[\"draw\"]}");
            var output = Map.of("output", Map.of("choices", List.of(Map.of("message", message,
                "finish_reason", index == 0 ? "tool_calls" : "stop"))),
                "usage", Map.of("input_tokens", 10, "output_tokens", 20, "total_tokens", 30), "request_id", "agent-test-" + index);
            byte[] bytes = json.writeValueAsBytes(output);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        try {
            var properties = new AgentProperties();
            properties.setApiKey("agent-test-key");
            properties.setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort());
            var configuration = new LotteryAgentConfiguration();
            try (var http = configuration.lotteryAgentHttpClient(properties)) {
                var snapshot = new ReviewEvidence("2026137", 12, 5, List.of(1, 2, 3, 4, 5, 6), List.of(), List.of(), false);
                var workflow = configuration.lotteryReviewAgentWorkflow(ignored -> snapshot, properties, json,
                    ObservationRegistry.NOOP, http, new MemorySaver(), writer);
                var result = workflow.run("http-case", new AgentRunRequest("核对蓝球差值", null), ignored -> { });
                assertThat(result.answer()).contains("7");
                assertThat(result.evidence()).singleElement().satisfies(link -> assertThat(link.id()).isEqualTo("draw"));
                assertThat(requests).hasValue(2);
                assertThat(secondRequest.get().toString()).contains("read_draw", "blueDelta", "previousBlue");
                var calls = ArgumentCaptor.forClass(LlmCallLog.class);
                verify(writer, times(2)).insert(calls.capture());
                assertThat(calls.getAllValues()).allSatisfy(call -> {
                    assertThat(call.getCallType()).isEqualTo(LlmCallType.AGENT_CHAT);
                    assertThat(call.getClientName()).isEqualTo("agent");
                    assertThat(call.getModelName()).isEqualTo(properties.getModel());
                    assertThat(call.getStatus()).isEqualTo("SUCCESS");
                    assertThat(call.getHttpStatus()).isEqualTo(200);
                    assertThat(call.getRequestBody()).contains("read_draw").doesNotContain("agent-test-key");
                    assertThat(call.getResponseBody()).contains("agent-test-");
                    assertThat(call.getInputTokens()).isEqualTo(10);
                    assertThat(call.getOutputTokens()).isEqualTo(20);
                    assertThat(call.getTotalTokens()).isEqualTo(30);
                    assertThat(call.getFinishedAt()).isAfterOrEqualTo(call.getStartedAt());
                    assertThat(call.getDurationMs()).isNotNegative();
                });
                assertThat(calls.getAllValues()).extracting(LlmCallLog::getFinishReason).containsExactly("tool_calls", "stop");
                assertThat(calls.getAllValues()).extracting(LlmCallLog::getProviderRequestId)
                    .containsExactly("agent-test-0", "agent-test-1");
                assertThat(json.readTree(calls.getAllValues().get(1).getRequestBody())).isEqualTo(secondRequest.get());
            }
        } finally {
            server.stop(0);
        }
    }

    @Test
    void recordsFailedModelRequestAsAgentChat() throws Exception {
        var json = new ObjectMapper().findAndRegisterModules();
        var writer = mock(LlmCallLogWriter.class);
        String error = "{\"code\":\"InvalidApiKey\",\"message\":\"Invalid API-key provided\",\"request_id\":\"agent-error\"}";
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/services/aigc/text-generation/generation", exchange -> {
            exchange.getRequestBody().readAllBytes();
            byte[] bytes = error.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(401, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        try {
            var properties = new AgentProperties();
            properties.setApiKey("agent-test-key");
            properties.setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort());
            var configuration = new LotteryAgentConfiguration();
            try (var http = configuration.lotteryAgentHttpClient(properties)) {
                var snapshot = new ReviewEvidence("2026137", 12, 5, List.of(1, 2, 3, 4, 5, 6), List.of(), List.of(), false);
                var workflow = configuration.lotteryReviewAgentWorkflow(ignored -> snapshot, properties, json,
                    ObservationRegistry.NOOP, http, new MemorySaver(), writer);

                assertThatThrownBy(() -> workflow.run("http-error", new AgentRunRequest("核对蓝球差值", null), ignored -> { }))
                    .isInstanceOf(Exception.class);

                var calls = ArgumentCaptor.forClass(LlmCallLog.class);
                verify(writer).insert(calls.capture());
                var call = calls.getValue();
                assertThat(call.getCallType()).isEqualTo(LlmCallType.AGENT_CHAT);
                assertThat(call.getStatus()).isEqualTo("HTTP_ERROR");
                assertThat(call.getHttpStatus()).isEqualTo(401);
                assertThat(call.getResponseBody()).isEqualTo(error);
                assertThat(call.getProviderRequestId()).isEqualTo("agent-error");
                assertThat(call.getInputTokens()).isNull();
            }
        } finally {
            server.stop(0);
        }
    }
}
