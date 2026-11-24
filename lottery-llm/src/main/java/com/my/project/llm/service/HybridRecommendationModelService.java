package com.my.project.llm.service;

import com.alibaba.cloud.ai.dashscope.api.DashScopeResponseFormat;
import com.alibaba.cloud.ai.dashscope.chat.DashScopeChatOptions;
import com.alibaba.fastjson2.JSON;
import com.my.project.infrastructure.persistence.entity.LlmCallType;
import com.my.project.llm.bo.HybridRecommendationInput;
import com.my.project.llm.bo.LotteryAdjustRespBo;
import com.my.project.llm.client.LlmCallLogCapture;
import com.my.project.llm.prompt.HybridRecommendationPrompt;
import com.my.project.llm.support.HybridRecommendationResponseParser;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.Assert;

import java.util.concurrent.TimeUnit;

@Slf4j
@Service
public class HybridRecommendationModelService {
    private final ChatClient client;
    private final DashScopeChatOptions responseOptions;

    public HybridRecommendationModelService(@Qualifier("lotteryPatternChatClient") ChatClient client,
            @Value("${lottery.llm.recommendation.max-tokens:4096}") int maxTokens) {
        Assert.isTrue(maxTokens > 0, "推荐 max-tokens 必须大于0");
        this.client = client;
        var schema = DashScopeResponseFormat.JsonSchemaConfig.builder().name("lottery_recommendation")
            .schema(JSON.parseObject(HybridRecommendationResponseParser.JSON_SCHEMA)).strict(true).build();
        var format = DashScopeResponseFormat.builder().type(DashScopeResponseFormat.Type.JSON_SCHEMA)
            .jsonScheme(schema).build();
        this.responseOptions = DashScopeChatOptions.builder().maxToken(maxTokens).responseFormat(format).build();
    }

    public LotteryAdjustRespBo recommend(HybridRecommendationInput input) {
        log.info("llm.recommend.start targetPeriod={} forecastCount={} optimizationFromCache={}",
            input.targetPeriod(), input.forecasts().stream().filter(item -> !item.values().isEmpty()).count(),
            input.optimizationSeed().fromCache());
        String instructions = HybridRecommendationPrompt.SYSTEM;
        if (!input.redTrendNumbers().isEmpty()) {
            instructions += HybridRecommendationPrompt.NUMBER_TREND;
        }
        String content = requestContent(input, instructions);
        try {
            return HybridRecommendationResponseParser.parse(input, content);
        } catch (IllegalStateException failure) {
            log.warn("llm.recommend.failed targetPeriod={} stage=validation reason={}", input.targetPeriod(), failure.getMessage());
            throw new IllegalStateException("推荐模型结果未通过校验：" + failure.getMessage(), failure);
        }
    }

    private String requestContent(HybridRecommendationInput input, String instructions) {
        long started = System.nanoTime();
        ChatResponse response;
        try {
            String userInput = JSON.toJSONString(input);
            response = LlmCallLogCapture.withType(LlmCallType.NUMBER_RECOMMENDATION, () -> client.prompt()
                .options(responseOptions).system(prompt -> prompt.text("{instructions}")
                    .param("instructions", instructions))
                .user(prompt -> prompt.text("{input}").param("input", userInput))
                .call().chatResponse());
        } catch (RuntimeException failure) {
            log.warn("llm.recommend.failed targetPeriod={} stage=provider elapsedMs={} exception={}",
                input.targetPeriod(), elapsedMs(started), failure.getClass().getSimpleName());
            throw new RecommendationRequestException("推荐模型请求失败，请检查模型配置、额度或网络后重试", failure);
        }
        var result = response == null || CollectionUtils.isEmpty(response.getResults())
            ? null : response.getResult();
        var finishReason = result == null || result.getMetadata() == null ? null : result.getMetadata().getFinishReason();
        if ("length".equalsIgnoreCase(finishReason)) {
            throw new RecommendationRequestException("推荐模型达到 %d token 输出上限，结果被截断"
                .formatted(responseOptions.getMaxTokens()), null);
        }
        return result == null || result.getOutput() == null ? null : result.getOutput().getText();
    }

    private static long elapsedMs(long started) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
    }

    private static final class RecommendationRequestException extends RuntimeException {
        private RecommendationRequestException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
