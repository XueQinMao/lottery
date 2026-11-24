package com.my.project.llm.agent;

import com.alibaba.cloud.ai.graph.checkpoint.savers.mysql.MysqlSaver;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.my.project.infrastructure.persistence.repository.LlmCallLogWriter;
import com.my.project.llm.agent.config.LotteryAgentConfiguration;
import com.my.project.llm.agent.port.ReviewEvidenceSource;
import com.my.project.llm.agent.runtime.AgentRunService;
import com.my.project.llm.config.LlmClientConfiguration;
import com.my.project.llm.config.ZoneTrendModelProperties;
import io.micrometer.observation.ObservationRegistry;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.convert.ApplicationConversionService;

import javax.sql.DataSource;
import java.sql.Connection;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AgentClientCompatibilityTest {
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void agentConfigurationCoexistsWithExistingTextAndVisionClients(boolean enabled) throws Exception {
        var dataSource = mock(DataSource.class);
        when(dataSource.getConnection()).thenReturn(mock(Connection.class));
        new ApplicationContextRunner().withUserConfiguration(LotteryAgentConfiguration.class, LlmClientConfiguration.class)
            .withInitializer(context -> context.getBeanFactory().setConversionService(ApplicationConversionService.getSharedInstance()))
            .withBean(ObjectMapper.class, () -> new ObjectMapper().findAndRegisterModules())
            .withBean(ObservationRegistry.class, () -> ObservationRegistry.NOOP)
            .withBean(LlmCallLogWriter.class, () -> mock(LlmCallLogWriter.class))
            .withBean(ReviewEvidenceSource.class, () -> mock(ReviewEvidenceSource.class))
            .withBean(DataSource.class, () -> dataSource)
            .withBean(ZoneTrendModelProperties.class, () -> {
                var properties = new ZoneTrendModelProperties();
                properties.setApiKey("legacy-vision-test-key");
                return properties;
            })
            .withPropertyValues("lottery.llm.analysis.api-key=legacy-text-test-key",
                "lottery.agent.enabled=" + enabled, "lottery.agent.api-key=agent-test-key")
            .run(context -> {
                assertThat(context).hasNotFailed();
                assertThat(context.getBeansOfType(ChatClient.class)).containsOnlyKeys("lotteryPatternChatClient", "lotteryZoneTrendChatClient");
                assertThat(context.containsBean("lotteryAgentHttpClient")).isEqualTo(enabled);
                assertThat(context.getBeansOfType(MysqlSaver.class)).hasSize(enabled ? 1 : 0);
                assertThat(context.getBeansOfType(AgentRunService.class)).hasSize(enabled ? 1 : 0);
            });
    }
}
