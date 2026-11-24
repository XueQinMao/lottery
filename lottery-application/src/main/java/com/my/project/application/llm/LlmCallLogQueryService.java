package com.my.project.application.llm;

import com.my.project.infrastructure.persistence.entity.LlmCallLog;
import com.my.project.infrastructure.persistence.entity.LlmCallType;
import com.my.project.infrastructure.persistence.repository.LlmCallLogRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class LlmCallLogQueryService {
    private final LlmCallLogRepository repository;

    public LogPage findPage(int page, int size, LlmCallType type) {
        var rows = repository.findPage(page, size, type);
        return new LogPage(rows.getRecords().stream().map(LlmCallLogQueryService::summary).toList(),
            rows.getCurrent(), rows.getSize(), rows.getTotal(), rows.getPages());
    }

    public Optional<LogDetail> findById(long id) {
        return repository.findById(id).map(row -> new LogDetail(summary(row), row.getResponseModelName(),
            row.getFinishedAt(), row.getFinishReason(), row.getErrorType(), row.getTraceId(),
            row.getVisionCallId(), row.getProviderRequestId(), row.getResponseId(),
            row.getRequestBody(), row.getResponseBody()));
    }

    private static LogSummary summary(LlmCallLog row) {
        return new LogSummary(row.getId().toString(), row.getCallType(), row.getClientName(), row.getModelName(),
            row.getStartedAt(), row.getDurationMs(), row.getStatus(), row.getHttpStatus(),
            row.getInputTokens(), row.getOutputTokens(), row.getTotalTokens());
    }

    public record LogPage(List<LogSummary> records, long current, long size, long total, long pages) { }

    public record LogSummary(String id, LlmCallType callType, String clientName, String modelName, Instant startedAt,
                             long durationMs, String status, Integer httpStatus,
                             Integer inputTokens, Integer outputTokens, Integer totalTokens) { }

    public record LogDetail(LogSummary summary, String responseModelName, Instant finishedAt,
                            String finishReason, String errorType, String traceId, String visionCallId,
                            String providerRequestId, String responseId, String requestBody, String responseBody) { }
}
