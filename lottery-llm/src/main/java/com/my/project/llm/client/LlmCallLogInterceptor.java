package com.my.project.llm.client;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.my.project.infrastructure.persistence.entity.LlmCallLog;
import com.my.project.infrastructure.persistence.entity.LlmCallType;
import com.my.project.infrastructure.persistence.repository.LlmCallLogWriter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.concurrent.TimeUnit;

@Slf4j
@RequiredArgsConstructor
public class LlmCallLogInterceptor implements ClientHttpRequestInterceptor {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String SUCCESS = "SUCCESS";
    private static final String HTTP_ERROR = "HTTP_ERROR";
    private static final String TRANSPORT_ERROR = "TRANSPORT_ERROR";
    private static final String INVALID_RESPONSE = "INVALID_RESPONSE";

    private final String clientName;
    private final LlmCallLogWriter writer;
    private final LlmCallType callType;

    public LlmCallLogInterceptor(String clientName, LlmCallLogWriter writer) {
        this(clientName, writer, null);
    }

    @Override
    public ClientHttpResponse intercept(HttpRequest request, byte[] body, ClientHttpRequestExecution execution)
            throws IOException {
        var row = new LlmCallLog();
        row.setCallType(callType == null ? LlmCallLogCapture.currentType() : callType);
        row.setClientName(clientName);
        row.setModelName(JSON.readTree(body).path("model").asText());
        row.setTraceId(MDC.get("traceId"));
        row.setVisionCallId(MDC.get("llmVisionCallId"));
        row.setRequestBody(new String(body, StandardCharsets.UTF_8));
        row.setStartedAt(Instant.now());
        long startNanos = System.nanoTime();

        ClientHttpResponse response = null;
        try {
            response = execution.execute(request, body);
            var status = response.getStatusCode();
            row.setHttpStatus(status.value());
            row.setProviderRequestId(response.getHeaders().getFirst("x-request-id"));
            row.setStatus(status.is2xxSuccessful() ? SUCCESS : HTTP_ERROR);
            // RestClient supplies a buffered response through BufferingClientHttpRequestFactory.
            recordResponse(row, response.getBody().readAllBytes());
            return response;
        } catch (IOException | RuntimeException failure) {
            if (response != null) {
                response.close();
            }
            row.setStatus(TRANSPORT_ERROR);
            row.setErrorType(failure.getClass().getSimpleName());
            throw failure;
        } finally {
            row.setFinishedAt(Instant.now());
            row.setDurationMs(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos));
            write(row);
        }
    }

    private static void recordResponse(LlmCallLog row, byte[] body) {
        row.setResponseBody(new String(body, StandardCharsets.UTF_8));
        try {
            var response = JSON.readTree(row.getResponseBody());
            if (response == null || !response.isObject()) {
                if (SUCCESS.equals(row.getStatus())) {
                    row.setStatus(INVALID_RESPONSE);
                }
                return;
            }
            String requestId = response.path("request_id").textValue();
            row.setResponseId(requestId);
            if (row.getProviderRequestId() == null) {
                row.setProviderRequestId(requestId);
            }
            row.setResponseModelName(response.path("model").textValue());
            row.setFinishReason(response.at("/output/choices/0/finish_reason").textValue());
            var usage = response.path("usage");
            row.setInputTokens(tokenCount(usage.path("input_tokens")));
            row.setOutputTokens(tokenCount(usage.path("output_tokens")));
            row.setTotalTokens(tokenCount(usage.path("total_tokens")));
        } catch (JsonProcessingException failure) {
            if (SUCCESS.equals(row.getStatus())) {
                row.setStatus(INVALID_RESPONSE);
                row.setErrorType(failure.getClass().getSimpleName());
            }
        }
    }

    private static Integer tokenCount(JsonNode node) {
        return node.isIntegralNumber() && node.canConvertToInt() && node.intValue() >= 0 ? node.intValue() : null;
    }

    private void write(LlmCallLog row) {
        try {
            writer.insert(row);
            LlmCallLogCapture.saved(row.getId());
        } catch (RuntimeException failure) {
            log.warn("llm.call_log.write_failed client={} model={} traceId={} providerRequestId={} errorType={}",
                row.getClientName(), row.getModelName(), row.getTraceId(), row.getProviderRequestId(),
                failure.getClass().getSimpleName());
        }
    }

}
