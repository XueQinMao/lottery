package com.my.project.llm.agent.runtime;

import com.my.project.llm.agent.config.AgentProperties;
import com.my.project.llm.agent.dto.AgentRunRequest;
import com.my.project.llm.agent.workflow.ReviewAgentWorkflow;
import lombok.extern.slf4j.Slf4j;
import reactor.core.publisher.Flux;

import java.time.Instant;
import java.util.NoSuchElementException;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.FutureTask;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

@Slf4j
public class AgentRunService implements AutoCloseable {
    private final ReviewAgentWorkflow workflow;
    private final AgentProperties properties;
    private final ConcurrentHashMap<String, AgentRun> runs = new ConcurrentHashMap<>();
    private final ThreadPoolExecutor workers;
    private final ScheduledThreadPoolExecutor deadlines;

    public AgentRunService(ReviewAgentWorkflow workflow, AgentProperties properties) {
        this.workflow = workflow;
        this.properties = properties;
        workers = new ThreadPoolExecutor(properties.getConcurrency(), properties.getConcurrency(), 30, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(properties.getQueueCapacity()),
            Thread.ofPlatform().daemon().name("lottery-agent-", 0).factory(), new ThreadPoolExecutor.AbortPolicy());
        workers.allowCoreThreadTimeOut(true);
        deadlines = new ScheduledThreadPoolExecutor(1, Thread.ofPlatform().daemon().name("lottery-agent-deadline-", 0).factory());
        deadlines.setRemoveOnCancelPolicy(true);
    }

    public synchronized AgentRun.View submit(AgentRunRequest request) {
        removeExpired();
        if (runs.size() >= properties.getMaxRuns()) {
            throw new RejectedExecutionException("复盘记录已达上限，请稍后再试");
        }
        String id = UUID.randomUUID().toString();
        var run = new AgentRun(id, request, Instant.now());
        var task = new FutureTask<Void>(() -> {
            execute(id, run, request);
            return null;
        });
        runs.put(id, run);
        try {
            var deadline = deadlines.schedule(() -> {
                run.cancel(true);
                workers.remove(task);
            }, properties.getRunTimeout().toMillis(), TimeUnit.MILLISECONDS);
            run.attach(task, deadline);
            workers.execute(task);
        } catch (RejectedExecutionException full) {
            run.cancel(false);
            runs.remove(id);
            throw new RejectedExecutionException("复盘分析繁忙，请稍后重试", full);
        }
        return run.view();
    }

    public AgentRun.View find(String id) {
        return require(id).view();
    }

    public AgentRun.View cancel(String id) {
        var run = require(id);
        run.cancel(false);
        workers.purge();
        return run.view();
    }

    public Flux<AgentRun.Event> events(String id, long after) {
        if (after < 0) {
            throw new IllegalArgumentException("事件序号不能为负数");
        }
        return require(id).events(after);
    }

    private void execute(String id, AgentRun run, AgentRunRequest request) {
        if (!run.start()) {
            return;
        }
        try {
            var result = workflow.run(id, request, run::progress);
            run.complete(result);
        } catch (Exception failure) {
            if (failure instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            if (!run.terminal()) {
                log.warn("agent.review.failed runId={} period={}", id, request.period(), failure);
                run.fail(failure instanceof NoSuchElementException ? failure.getMessage() : "复盘分析未完成，请稍后重试");
            }
        }
    }

    private AgentRun require(String id) {
        removeExpired();
        var run = runs.get(id);
        if (run == null) {
            throw new NoSuchElementException("分析任务不存在或已过期");
        }
        return run;
    }

    private void removeExpired() {
        var cutoff = Instant.now().minus(properties.getRetention());
        runs.entrySet().removeIf(entry -> {
            var view = entry.getValue().view();
            return view.finishedAt() != null && view.finishedAt().isBefore(cutoff);
        });
    }

    @Override
    public void close() {
        runs.values().forEach(run -> run.cancel(false));
        workers.shutdownNow();
        deadlines.shutdownNow();
    }
}
