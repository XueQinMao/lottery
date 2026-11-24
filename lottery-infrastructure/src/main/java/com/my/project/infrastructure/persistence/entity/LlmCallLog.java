package com.my.project.infrastructure.persistence.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

@Getter
@Setter
@TableName("t_llm_call_log")
public class LlmCallLog {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    private LlmCallType callType;
    private String clientName;
    private String modelName;
    private String responseModelName;
    private String traceId;
    private String visionCallId;
    private String providerRequestId;
    private String responseId;
    private String requestBody;
    private String responseBody;
    private Integer inputTokens;
    private Integer outputTokens;
    private Integer totalTokens;
    private String finishReason;
    private String status;
    private Integer httpStatus;
    private String errorType;
    private Instant startedAt;
    private Instant finishedAt;
    private Long durationMs;
}
