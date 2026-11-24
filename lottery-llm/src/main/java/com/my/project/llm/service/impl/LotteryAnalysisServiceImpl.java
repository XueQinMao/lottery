package com.my.project.llm.service.impl;

import com.my.project.infrastructure.persistence.entity.LlmCallType;
import com.my.project.llm.client.LlmCallLogCapture;
import com.my.project.llm.prompt.LotteryPatternAnalysisPrompt;
import com.my.project.llm.bo.PatternFeatureAnalysisBo;
import com.my.project.llm.bo.PatternFeatureAnalysisReqBo;
import com.my.project.llm.support.PatternAnalysisParser;
import com.my.project.llm.service.LotteryAnalysisService;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.retry.NonTransientAiException;
import org.springframework.ai.retry.TransientAiException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.stereotype.Service;
import java.time.Duration;

/**
 * LotteryAnalysisServiceImpl
 *
 * <p>负责单形态模型调用、有限重试和输出校验；特征请求由应用层串行调度。
 *
 * @author 刘强
 * @version 2026/08/19
 **/
@Slf4j
@Service
public class LotteryAnalysisServiceImpl implements LotteryAnalysisService {

    private final ChatClient lotteryPatternChatClient;

    @Value("${lottery.llm.analysis.retry-delay:2s}")
    private Duration retryDelay = Duration.ofSeconds(2);

    private static final int MAX_ATTEMPTS = 2;

    public LotteryAnalysisServiceImpl(@Qualifier("lotteryPatternChatClient") ChatClient lotteryPatternChatClient) {
        this.lotteryPatternChatClient = lotteryPatternChatClient;
    }

    @Override
    public synchronized PatternFeatureAnalysisBo analyzePattern(PatternFeatureAnalysisReqBo request) {
        if (request == null || request.getObservations() == null
                || request.getObservations().size() != PatternFeatureAnalysisReqBo.HISTORY_SIZE) {
            throw new IllegalArgumentException("形态描述分析必须提供30期开奖");
        }
        var parameters = LotteryPatternAnalysisPrompt.prepare(request);
        String correction = "";
        String failureReason = "特征模型调用被中断";
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            ChatResponse response = null;
            String content = "";
            try {
                if (Thread.currentThread().isInterrupted()) break;
                var promptParameters = parameters.withFeedback(correction);
                response = LlmCallLogCapture.withType(LlmCallType.FEATURE_ANALYSIS, () -> lotteryPatternChatClient.prompt()
                    .user(user -> user.text(LotteryPatternAnalysisPrompt.USER).params(promptParameters))
                    .call().chatResponse());
                content = requireContent(response);
                return PatternAnalysisParser.parse(content, request);
            } catch (Exception e) {
                failureReason = StringUtils.defaultIfBlank(e.getMessage(), e.getClass().getSimpleName());
                var failure = classify(e);
                boolean providerFailure = failure != FailureKind.VALIDATION;
                log.warn("形态描述 [{}] 第{}/{}次{}失败: {}", request.getLabel(), attempt, MAX_ATTEMPTS,
                    providerFailure ? "服务调用" : "输出校验", e.getMessage());
                if (!providerFailure && !content.isEmpty()) {
                    String preview = StringUtils.left(content, 2000)
                        .replace("\r", "\\r").replace("\n", "\\n");
                    log.warn("形态输出诊断 [{}] finishReason={}，字符数={}，原文前2000字符={}",
                        request.getLabel(), response.getResult().getMetadata().getFinishReason(), content.length(), preview);
                }
                if (attempt == MAX_ATTEMPTS || failure == FailureKind.PERMANENT_PROVIDER) break;
                // Network/service failures are not arithmetic errors. Only validation
                // failures send specific correction feedback to the next model call.
                correction = providerFailure ? "" : "上次回答未通过校验：" + e.getMessage()
                    + "。逐期特征必须按position顺序原样引用输入value，不要重新估算。"
                    + "所有数组只允许双引号字符串。请修正并重新完整输出两个部分；不要仅返回修正项。";
                if (providerFailure && !pauseBeforeRetry()) break;
            }
        }
        return PatternFeatureAnalysisBo.builder().code(request.getCode()).label(request.getLabel())
            .status("UNAVAILABLE").source("llm-pattern").observations(request.getObservations())
            .sampleSize(request.getObservations().size())
            .failureReason(StringUtils.abbreviate(failureReason, 500))
            .patternSummary("特征分析未完成，请重新分析。")
            .likelyValues(java.util.List.of()).unlikelyValues(java.util.List.of()).build();
    }

    private static String requireContent(ChatResponse response) {
        if (response == null || CollectionUtils.isEmpty(response.getResults())
                || response.getResult().getOutput() == null
                || StringUtils.isBlank(response.getResult().getOutput().getText())) {
            throw new EmptyModelResponseException("特征模型未返回有效choices/content（空响应），不是特征计算结果");
        }
        return response.getResult().getOutput().getText();
    }

    private static FailureKind classify(Exception failure) {
        return switch (failure) {
            case NonTransientAiException ignored -> FailureKind.PERMANENT_PROVIDER;
            case RestClientResponseException response when response.getStatusCode().is4xxClientError()
                    && response.getStatusCode().value() != 429 -> FailureKind.PERMANENT_PROVIDER;
            case EmptyModelResponseException ignored -> FailureKind.RETRYABLE_PROVIDER;
            case TransientAiException ignored -> FailureKind.RETRYABLE_PROVIDER;
            case RestClientException ignored -> FailureKind.RETRYABLE_PROVIDER;
            default -> FailureKind.VALIDATION;
        };
    }

    private boolean pauseBeforeRetry() {
        try {
            Thread.sleep(retryDelay);
            return true;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private enum FailureKind { VALIDATION, RETRYABLE_PROVIDER, PERMANENT_PROVIDER }

    private static final class EmptyModelResponseException extends RuntimeException {
        private EmptyModelResponseException(String message) { super(message); }
    }

}
