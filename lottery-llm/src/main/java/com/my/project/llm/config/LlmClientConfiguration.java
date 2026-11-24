package com.my.project.llm.config;

import com.alibaba.cloud.ai.dashscope.api.DashScopeApi;
import com.alibaba.cloud.ai.dashscope.chat.DashScopeChatModel;
import com.alibaba.cloud.ai.dashscope.chat.DashScopeChatOptions;
import com.alibaba.cloud.ai.dashscope.common.DashScopeApiConstants;
import com.my.project.infrastructure.persistence.repository.LlmCallLogWriter;
import com.my.project.llm.client.LlmCallLogInterceptor;
import com.my.project.llm.prompt.LotteryPatternAnalysisPrompt;
import com.my.project.llm.prompt.ZoneTrendPrompt;
import io.micrometer.observation.ObservationRegistry;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.http.client.BufferingClientHttpRequestFactory;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.retry.support.RetryTemplate;
import org.springframework.web.client.RestClient;
import java.time.Duration;
import java.net.http.HttpClient;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.Assert;
import lombok.extern.slf4j.Slf4j;

/**
 * LlmClientConfiguration
 *
 * <p>使用百炼原生接口，关闭深度思考。
 *
 * <p>提供两个 ChatClient：
 * <ul>
 *     <li>{@code lotteryPatternChatClient}：文本特征分析和号码推荐</li>
 *     <li>{@code lotteryZoneTrendChatClient}：三区走势图多模态分析</li>
 * </ul>
 *
 * @author 刘强
 * @version 2026/08/13
 **/
@Configuration
@Slf4j
@RequiredArgsConstructor
public class LlmClientConfiguration {
    private static final String QWEN4_MAX = "qwen4-max";

    private final LlmCallLogWriter callLogWriter;
    private final ObservationRegistry observationRegistry;

    @Bean(destroyMethod = "close")
    public HttpClient featureAnalysisHttpClient(
            @Value("${lottery.llm.analysis.connect-timeout:10s}") Duration connectTimeout) {
        return HttpClient.newBuilder().connectTimeout(connectTimeout).build();
    }

    @Bean
    public ChatClient lotteryPatternChatClient(
            @Value("${lottery.llm.analysis.api-key:}") String apiKey,
            @Value("${lottery.llm.analysis.base-url:" + DashScopeApiConstants.DEFAULT_BASE_URL + "}") String baseUrl,
            @Qualifier("featureAnalysisHttpClient") HttpClient httpClient,
            @Value("${lottery.llm.analysis.read-timeout:120s}") Duration readTimeout,
            @Value("${lottery.llm.analysis.model:qwen-flash}") String model,
            @Value("${lottery.llm.analysis.temperature:0.2}") Double temperature,
            @Value("${lottery.llm.analysis.max-tokens:2048}") Integer maxTokens) {
        Assert.hasText(apiKey, "特征分析使用百炼，请设置环境变量 DASHSCOPE_API_KEY");
        Assert.isTrue(maxTokens != null && maxTokens > 0, "特征分析 max-tokens 必须大于0");
        log.info("特征分析客户端：平台=百炼，模型={}，深度思考=关闭，输出上限={} tokens", model, maxTokens);
        // 百炼的 qwen4-max 即使只接收文本，也使用多模态端点。
        return bailianChatClient("text", new BailianClientSettings(apiKey, baseUrl, readTimeout, model, temperature,
            maxTokens, LotteryPatternAnalysisPrompt.SYSTEM, QWEN4_MAX.equals(model)), httpClient);
    }

    @Bean
    public ChatClient lotteryZoneTrendChatClient(ZoneTrendModelProperties properties,
            @Qualifier("featureAnalysisHttpClient") HttpClient httpClient) {
        Assert.isTrue(properties.getMaxTokens() > 0, "三区走势分析 max-tokens 必须大于0");
        return bailianChatClient("vision", new BailianClientSettings(properties.getApiKey(), properties.getBaseUrl(),
            properties.getReadTimeout(), properties.getModel(), 0.2, properties.getMaxTokens(),
            ZoneTrendPrompt.SYSTEM, true), httpClient);
    }

    private ChatClient bailianChatClient(String clientName, BailianClientSettings settings, HttpClient httpClient) {
        // Spring's JDK transport bounds the complete response, including a body
        // kept alive by whitespace while the provider waits for capacity.
        var requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(settings.readTimeout());
        var restClient = RestClient.builder().requestFactory(new BufferingClientHttpRequestFactory(requestFactory))
            .requestInterceptor(new LlmCallLogInterceptor(clientName, callLogWriter));
        var api = DashScopeApi.builder().apiKey(settings.apiKey()).baseUrl(nativeBaseUrl(settings.baseUrl()))
            .restClientBuilder(restClient).build();
        // 重试由调用方决定，避免模型客户端自动补发计费请求。
        var options = DashScopeChatOptions.builder().model(settings.model()).temperature(settings.temperature())
            .maxToken(settings.maxTokens()).enableThinking(false).multiModel(settings.multimodal()).build();
        var featureModel = DashScopeChatModel.builder().dashScopeApi(api)
            .defaultOptions(options)
            .observationRegistry(observationRegistry)
            .retryTemplate(RetryTemplate.builder().maxAttempts(1).build()).build();
        return ChatClient.builder(featureModel, observationRegistry, null, null)
            .defaultOptions(options)
            .defaultSystem(settings.systemPrompt()).build();
    }

    private static String nativeBaseUrl(String baseUrl) {
        // 已有环境可能仍配置百炼兼容接口的后缀。
        return baseUrl.replaceFirst("/compatible-mode/?$", "");
    }

    private record BailianClientSettings(String apiKey, String baseUrl, Duration readTimeout, String model,
                                         Double temperature, Integer maxTokens, String systemPrompt,
                                         boolean multimodal) { }

}
