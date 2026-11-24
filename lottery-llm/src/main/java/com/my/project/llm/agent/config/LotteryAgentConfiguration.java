package com.my.project.llm.agent.config;

import com.alibaba.cloud.ai.dashscope.api.DashScopeApi;
import com.alibaba.cloud.ai.dashscope.chat.DashScopeChatModel;
import com.alibaba.cloud.ai.dashscope.chat.DashScopeChatOptions;
import com.alibaba.cloud.ai.graph.checkpoint.BaseCheckpointSaver;
import com.alibaba.cloud.ai.graph.checkpoint.savers.mysql.CreateOption;
import com.alibaba.cloud.ai.graph.checkpoint.savers.mysql.MysqlSaver;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.my.project.infrastructure.persistence.entity.LlmCallType;
import com.my.project.infrastructure.persistence.repository.LlmCallLogWriter;
import com.my.project.llm.agent.port.ReviewEvidenceSource;
import com.my.project.llm.agent.runtime.AgentRunService;
import com.my.project.llm.agent.workflow.ReviewAgentWorkflow;
import com.my.project.llm.client.LlmCallLogInterceptor;
import io.micrometer.observation.ObservationRegistry;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.BufferingClientHttpRequestFactory;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.retry.support.RetryTemplate;
import org.springframework.util.Assert;
import org.springframework.web.client.RestClient;

import javax.sql.DataSource;
import java.net.http.HttpClient;
import java.time.Duration;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "lottery.agent", name = "enabled", havingValue = "true")
@EnableConfigurationProperties(AgentProperties.class)
public class LotteryAgentConfiguration {
    @Bean(name = "lotteryAgentHttpClient", destroyMethod = "close")
    public HttpClient lotteryAgentHttpClient(AgentProperties properties) {
        Assert.isTrue(StringUtils.isNotBlank(properties.getApiKey()), "启用Agent需要配置LOTTERY_AGENT_API_KEY");
        Assert.isTrue(properties.getConcurrency() >= 1 && properties.getConcurrency() <= 4, "Agent并发数应为1至4");
        Assert.isTrue(properties.getQueueCapacity() >= 1 && properties.getQueueCapacity() <= 20, "Agent队列容量应为1至20");
        Assert.isTrue(properties.getMaxRuns() >= 1 && properties.getMaxRuns() <= 500, "Agent保留任务数应为1至500");
        Assert.isTrue(properties.getModelCallLimit() >= 2 && properties.getModelCallLimit() <= 8, "Agent模型调用上限应为2至8");
        positive(properties.getReadTimeout(), "Agent读取超时");
        positive(properties.getRunTimeout(), "Agent任务超时");
        positive(properties.getRetention(), "Agent任务保留时间");
        return HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    }

    @Bean
    @DependsOnDatabaseInitialization
    public BaseCheckpointSaver lotteryReviewCheckpointSaver(DataSource dataSource) {
        return MysqlSaver.builder().dataSource(dataSource).createOption(CreateOption.CREATE_NONE)
            .maxCachedThreads(0).build();
    }

    @Bean
    public ReviewAgentWorkflow lotteryReviewAgentWorkflow(ReviewEvidenceSource source, AgentProperties properties,
            ObjectMapper mapper, ObservationRegistry observations,
            @Qualifier("lotteryAgentHttpClient") HttpClient httpClient,
            @Qualifier("lotteryReviewCheckpointSaver") BaseCheckpointSaver checkpointSaver,
            LlmCallLogWriter callLogWriter) {
        var transport = new JdkClientHttpRequestFactory(httpClient);
        transport.setReadTimeout(properties.getReadTimeout());
        var restClient = RestClient.builder().requestFactory(new BufferingClientHttpRequestFactory(transport))
            .requestInterceptor(new LlmCallLogInterceptor("agent", callLogWriter, LlmCallType.AGENT_CHAT));
        var api = DashScopeApi.builder().apiKey(properties.getApiKey())
            .baseUrl(properties.getBaseUrl().replaceFirst("/compatible-mode/?$", ""))
            .restClientBuilder(restClient).build();
        var options = DashScopeChatOptions.builder().model(properties.getModel()).enableThinking(false)
            .temperature(0.2).maxToken(2048).multiModel("qwen4-max".equals(properties.getModel())).build();
        var model = DashScopeChatModel.builder().dashScopeApi(api).defaultOptions(options)
            .observationRegistry(observations).retryTemplate(RetryTemplate.builder().maxAttempts(1).build()).build();
        var json = mapper.copy().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
        return new ReviewAgentWorkflow(source, model, json, properties.getModelCallLimit(), checkpointSaver);
    }

    @Bean(destroyMethod = "close")
    public AgentRunService lotteryAgentRunService(ReviewAgentWorkflow workflow, AgentProperties properties) {
        return new AgentRunService(workflow, properties);
    }

    private static void positive(Duration duration, String label) {
        Assert.isTrue(duration != null && !duration.isNegative() && !duration.isZero()
            && duration.compareTo(Duration.ofHours(1)) <= 0, label + "应大于0且不超过1小时");
    }
}
