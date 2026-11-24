package com.my.project.llm.agent.runtime;

import com.my.project.llm.agent.dto.AgentResult;
import com.my.project.llm.agent.dto.AgentRunRequest;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledFuture;

public class AgentRun {
    public enum Status { QUEUED, RUNNING, COMPLETED, FAILED, CANCELLED, TIMED_OUT }

    private final String id;
    private final AgentRunRequest request;
    private final Instant createdAt;
    private final List<Event> events = new ArrayList<>();
    private final Sinks.Many<Event> updates = Sinks.many().replay().limit(16);
    private Status status = Status.QUEUED;
    private Instant finishedAt;
    private AgentResult result;
    private String error;
    private Future<?> task;
    private ScheduledFuture<?> timeout;

    public AgentRun(String id, AgentRunRequest request, Instant createdAt) {
        this.id = id;
        this.request = request;
        this.createdAt = createdAt;
        emit("QUEUED", "等待复盘分析");
    }

    public synchronized void attach(Future<?> task, ScheduledFuture<?> timeout) {
        this.task = task;
        this.timeout = timeout;
        if (terminal()) {
            timeout.cancel(false);
            task.cancel(true);
        }
    }

    public synchronized boolean start() {
        if (terminal()) {
            return false;
        }
        status = Status.RUNNING;
        emit("RUNNING", "开始复盘");
        return true;
    }

    public synchronized void progress(String message) {
        if (!terminal()) {
            emit("PROGRESS", message);
        }
    }

    public synchronized void complete(AgentResult result) {
        if (terminal()) {
            return;
        }
        this.result = result;
        finish(Status.COMPLETED, "复盘完成");
    }

    public synchronized void fail(String error) {
        if (terminal()) {
            return;
        }
        this.error = error;
        finish(Status.FAILED, error);
    }

    public synchronized void cancel(boolean timedOut) {
        if (terminal()) {
            return;
        }
        error = timedOut ? "分析超时，请稍后重试" : "分析已取消";
        finish(timedOut ? Status.TIMED_OUT : Status.CANCELLED, error);
        if (task != null) {
            task.cancel(true);
        }
    }

    public synchronized View view() {
        return new View(id, request.question(), request.period(), status, result, error, createdAt, finishedAt, List.copyOf(events));
    }

    public Flux<Event> events(long after) {
        return updates.asFlux().filter(event -> event.sequence() > after);
    }

    public synchronized boolean terminal() {
        return finishedAt != null;
    }

    private void finish(Status status, String message) {
        this.status = status;
        finishedAt = Instant.now();
        if (timeout != null) {
            timeout.cancel(false);
        }
        emit(status.name(), message);
        updates.tryEmitComplete();
    }

    private void emit(String type, String message) {
        var event = new Event(events.size() + 1L, type, message);
        events.add(event);
        updates.tryEmitNext(event);
    }

    public record Event(long sequence, String type, String message) { }

    public record View(String id, String question, String requestedPeriod, Status status, AgentResult result,
                       String error, Instant createdAt, Instant finishedAt, List<Event> events) { }
}
