package com.my.project.llm.config;

import com.alibaba.cloud.ai.dashscope.common.DashScopeApiConstants;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import java.time.Duration;

@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "lottery.llm.zone-trend")
public class ZoneTrendModelProperties {
    private String apiKey = "";
    // The configured URL is part of the existing vision cache key.
    private String baseUrl = DashScopeApiConstants.DEFAULT_BASE_URL + "/compatible-mode";
    private String model = "qwen3-vl-plus";
    private Duration readTimeout = Duration.ofSeconds(120);
    private int maxTokens = 4096;
}
