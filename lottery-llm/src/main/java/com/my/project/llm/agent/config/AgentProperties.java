package com.my.project.llm.agent.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@Getter
@Setter
@ConfigurationProperties(prefix = "lottery.agent")
public class AgentProperties {
    private String apiKey;
    private String baseUrl = "https://dashscope.aliyuncs.com";
    private String model = "qwen-plus";
    private Duration readTimeout = Duration.ofSeconds(30);
    private Duration runTimeout = Duration.ofSeconds(100);
    private Duration retention = Duration.ofMinutes(30);
    private int concurrency = 2;
    private int queueCapacity = 4;
    private int maxRuns = 100;
    private int modelCallLimit = 4;
}
