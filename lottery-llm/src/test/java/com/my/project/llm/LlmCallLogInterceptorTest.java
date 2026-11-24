package com.my.project.llm;

import com.my.project.infrastructure.persistence.entity.LlmCallLog;
import com.my.project.infrastructure.persistence.entity.LlmCallType;
import com.my.project.infrastructure.persistence.repository.LlmCallLogWriter;
import com.my.project.llm.client.LlmCallLogInterceptor;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpMethod;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.mock.http.client.MockClientHttpResponse;

import java.net.SocketTimeoutException;
import java.net.URI;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class LlmCallLogInterceptorTest {
    private final LlmCallLogWriter writer = mock(LlmCallLogWriter.class);
    private final LlmCallLogInterceptor interceptor = new LlmCallLogInterceptor("vision", writer);
    private final MockClientHttpRequest request =
        new MockClientHttpRequest(HttpMethod.POST, URI.create("http://localhost/api/v1/services/aigc/multimodal-generation/generation"));
    private final byte[] input = """
        {"model":"qwen-vl","input":{"messages":[{"role":"user","content":[
          {"image":"data:image/png;base64,AA=="},{"text":"走势图"}]}]},
          "parameters":{"enable_thinking":false}}
        """.getBytes(StandardCharsets.UTF_8);

    @Test
    void recordsTheSentPayloadAndProviderUsageWithoutConsumingTheResponse() throws Exception {
        String output = """
            {"request_id":"completion-1",
             "output":{"choices":[{"message":{"content":"走势分析"},"finish_reason":"length"}]},
             "usage":{"input_tokens":10,"output_tokens":0,"total_tokens":10}}
            """;
        var upstream = repeatableResponse(output.getBytes(StandardCharsets.UTF_8), HttpStatus.OK);
        upstream.getHeaders().set("x-request-id", "provider-1");
        request.getHeaders().setBearerAuth("fixture-secret");

        try (var response = interceptor.intercept(request, input, (sent, body) -> {
            assertArrayEquals(input, body);
            assertEquals("Bearer fixture-secret", sent.getHeaders().getFirst(HttpHeaders.AUTHORIZATION));
            return upstream;
        })) {
            assertEquals(output, new String(response.getBody().readAllBytes(), StandardCharsets.UTF_8));
        }

        var row = recordedCall();
        assertEquals("vision", row.getClientName());
        assertEquals(LlmCallType.UNKNOWN, row.getCallType());
        assertEquals("qwen-vl", row.getModelName());
        assertNull(row.getResponseModelName());
        assertEquals("provider-1", row.getProviderRequestId());
        assertEquals("completion-1", row.getResponseId());
        assertEquals("SUCCESS", row.getStatus());
        assertEquals(200, row.getHttpStatus());
        assertEquals("length", row.getFinishReason());
        assertEquals(10, row.getInputTokens());
        assertEquals(0, row.getOutputTokens());
        assertEquals(10, row.getTotalTokens());
        assertTrue(row.getRequestBody().contains("data:image/png;base64,AA=="));
        assertEquals(new String(input, StandardCharsets.UTF_8), row.getRequestBody());
        assertFalse(row.getRequestBody().contains("fixture-secret"));
        assertEquals(output, row.getResponseBody());
        assertNotNull(row.getStartedAt());
        assertFalse(row.getFinishedAt().isBefore(row.getStartedAt()));
        assertTrue(row.getDurationMs() >= 0);
    }

    @Test
    void recordsHttpFailureWithItsBodyAndUnknownUsage() throws Exception {
        String output = "Service unavailable";
        var upstream = repeatableResponse(output.getBytes(StandardCharsets.UTF_8), HttpStatus.SERVICE_UNAVAILABLE);

        try (var response = interceptor.intercept(request, input, (sent, body) -> upstream)) {
            assertEquals(HttpStatus.SERVICE_UNAVAILABLE, response.getStatusCode());
            assertEquals(output, new String(response.getBody().readAllBytes(), StandardCharsets.UTF_8));
        }

        var row = recordedCall();
        assertEquals("HTTP_ERROR", row.getStatus());
        assertEquals(503, row.getHttpStatus());
        assertEquals(output, row.getResponseBody());
        assertNull(row.getInputTokens());
        assertNull(row.getOutputTokens());
        assertNull(row.getTotalTokens());
    }

    @Test
    void recordsTheRequestWhenTheTransportFailsWithoutMaskingTheOriginalException() {
        var timeout = new SocketTimeoutException("provider timed out");
        ClientHttpRequestExecution execution = (sent, body) -> { throw timeout; };

        assertSame(timeout, assertThrows(SocketTimeoutException.class,
            () -> interceptor.intercept(request, input, execution)));

        var row = recordedCall();
        assertEquals("TRANSPORT_ERROR", row.getStatus());
        assertEquals("SocketTimeoutException", row.getErrorType());
        assertNull(row.getHttpStatus());
        assertNull(row.getResponseBody());
        assertNotNull(row.getRequestBody());
    }

    @Test
    void returnsTheProviderResponseWhenTheDatabaseWriteFails() throws Exception {
        doThrow(new IllegalStateException("database unavailable")).when(writer).insert(any());
        byte[] output = "{\"output\":{\"choices\":[]}}".getBytes(StandardCharsets.UTF_8);
        var upstream = repeatableResponse(output, HttpStatus.OK);

        try (var response = interceptor.intercept(request, input, (sent, body) -> upstream)) {
            assertArrayEquals(output, response.getBody().readAllBytes());
        }
    }

    private static MockClientHttpResponse repeatableResponse(byte[] body, HttpStatus status) {
        return new MockClientHttpResponse(body, status) {
            @Override
            public ByteArrayInputStream getBody() {
                return new ByteArrayInputStream(body);
            }
        };
    }

    private LlmCallLog recordedCall() {
        var captor = ArgumentCaptor.forClass(LlmCallLog.class);
        verify(writer).insert(captor.capture());
        return captor.getValue();
    }
}
