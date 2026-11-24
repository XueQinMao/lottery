package com.my.project.api.agent;

import com.my.project.api.response.ApiResponse;
import com.my.project.llm.agent.dto.AgentRunRequest;
import com.my.project.llm.agent.runtime.AgentRun;
import com.my.project.llm.agent.runtime.AgentRunService;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;

import java.net.URI;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.concurrent.RejectedExecutionException;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/agent")
@ConditionalOnProperty(prefix = "lottery.agent", name = "enabled", havingValue = "true")
public class AgentController {
    private final AgentRunService runs;

    @GetMapping("/capabilities")
    public ApiResponse<Map<String, Object>> capabilities() {
        return ApiResponse.success(Map.of("workflows", new String[]{"review"}, "readOnly", true));
    }

    @PostMapping("/runs")
    public ResponseEntity<ApiResponse<AgentRun.View>> submit(@RequestBody AgentRunRequest request) {
        var run = runs.submit(request);
        return ResponseEntity.accepted().location(URI.create("/api/agent/runs/" + run.id()))
            .body(ApiResponse.success(run));
    }

    @GetMapping("/runs/{id}")
    public ApiResponse<AgentRun.View> find(@PathVariable String id) {
        return ApiResponse.success(runs.find(id));
    }

    @DeleteMapping("/runs/{id}")
    public ApiResponse<AgentRun.View> cancel(@PathVariable String id) {
        return ApiResponse.success(runs.cancel(id));
    }

    @GetMapping(value = "/runs/{id}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<AgentRun.Event>> events(@PathVariable String id,
            @RequestParam(defaultValue = "0") long after,
            @RequestHeader(value = "Last-Event-ID", required = false) Long lastEventId) {
        long cursor = lastEventId == null ? after : lastEventId;
        return runs.events(id, cursor).map(event -> ServerSentEvent.builder(event)
            .id(Long.toString(event.sequence())).event("progress").build());
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiResponse<Void>> invalid(IllegalArgumentException failure) {
        return error(HttpStatus.BAD_REQUEST, failure.getMessage());
    }

    @ExceptionHandler(NoSuchElementException.class)
    public ResponseEntity<ApiResponse<Void>> missing(NoSuchElementException failure) {
        return error(HttpStatus.NOT_FOUND, failure.getMessage());
    }

    @ExceptionHandler(RejectedExecutionException.class)
    public ResponseEntity<ApiResponse<Void>> busy(RejectedExecutionException failure) {
        return error(HttpStatus.TOO_MANY_REQUESTS, failure.getMessage());
    }

    private static ResponseEntity<ApiResponse<Void>> error(HttpStatus status, String message) {
        return ResponseEntity.status(status).body(new ApiResponse<>(status.value(), message, null));
    }
}
