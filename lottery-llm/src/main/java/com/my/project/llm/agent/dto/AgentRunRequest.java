package com.my.project.llm.agent.dto;

import org.apache.commons.lang3.StringUtils;

import java.util.HashSet;
import java.util.regex.Pattern;

public record AgentRunRequest(String question, String period) {
    private static final Pattern PERIOD_IN_QUESTION = Pattern.compile("(?<![0-9])[1-9][0-9]{6}(?![0-9])");

    public AgentRunRequest {
        if (StringUtils.isBlank(question) || question.length() > 1200) {
            throw new IllegalArgumentException("请输入1至1200字的复盘问题");
        }
        question = question.strip();
        period = StringUtils.trimToNull(period);
        if (period != null && (!period.matches("[1-9][0-9]{6}") || period.endsWith("000"))) {
            throw new IllegalArgumentException("期号应为7位数字");
        }
        var matcher = PERIOD_IN_QUESTION.matcher(question);
        var mentioned = new HashSet<String>();
        while (matcher.find()) {
            mentioned.add(matcher.group());
        }
        if (mentioned.size() > 1 || (period != null && !mentioned.isEmpty() && !mentioned.contains(period))) {
            throw new IllegalArgumentException("每次复盘一个期号，请核对问题和所选期号");
        }
        if (period == null && !mentioned.isEmpty()) {
            period = mentioned.iterator().next();
            if (period.endsWith("000")) {
                throw new IllegalArgumentException("期号不能以000结尾");
            }
        }
    }
}
