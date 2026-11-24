package com.my.project.llm.agent.tool;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.my.project.llm.agent.dto.AgentResult.EvidenceLink;
import com.my.project.llm.agent.dto.ReviewEvidence;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.ai.tool.function.FunctionToolCallback;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

public class ReviewTools {
    private final ReviewEvidence snapshot;
    private final ObjectMapper json;
    private final Map<String, EvidenceLink> issued = new LinkedHashMap<>();

    public ReviewTools(ReviewEvidence snapshot, ObjectMapper json) {
        this.snapshot = snapshot;
        this.json = json;
    }

    public List<ToolCallback> callbacks() {
        Function<EmptyQuery, String> draw = ignored -> readDraw();
        Function<FeatureQuery, String> feature = this::readFeature;
        Function<EmptyQuery, String> recommendations = ignored -> readRecommendations();
        return List.of(
            FunctionToolCallback.builder("read_draw", draw).inputType(EmptyQuery.class)
                .description("读取已锁定期的开奖及上期蓝球，计算蓝球两期差值，取得证据draw").build(),
            FunctionToolCallback.builder("read_feature", feature).inputType(FeatureQuery.class)
                .description("读取某项开奖前特征预测、候选顺序和复盘结果，取得feature-特征代码证据").build(),
            FunctionToolCallback.builder("read_recommendations", recommendations).inputType(EmptyQuery.class)
                .description("读取该期已存推荐的蓝球在单式及复式中的覆盖，取得recommendations证据。候选传入详情缺失").build());
    }

    public synchronized List<EvidenceLink> links(List<String> ids) {
        if (ids == null || ids.isEmpty() || ids.size() > 12 || ids.stream().distinct().count() != ids.size()
                || ids.stream().anyMatch(id -> !issued.containsKey(id))) {
            throw new IllegalArgumentException("回答须引用本次工具实际取得的1至12项不同证据");
        }
        return ids.stream().map(issued::get).toList();
    }

    private String readDraw() {
        var facts = new LinkedHashMap<String, Object>();
        facts.put("period", snapshot.period());
        facts.put("reds", snapshot.reds());
        facts.put("blue", snapshot.blue());
        facts.put("previousBlue", snapshot.previousBlue());
        facts.put("blueDelta", snapshot.previousBlue() == null ? null : snapshot.blue() - snapshot.previousBlue());
        return evidence("draw", "开奖及蓝球差值", facts);
    }

    private String readFeature(FeatureQuery query) {
        var selected = snapshot.features().stream().filter(feature -> feature.code().equals(query.code()))
            .findFirst();
        if (selected.isEmpty()) {
            return "该特征记录缺失，请从已提供的特征代码中选择";
        }
        var feature = selected.orElseThrow();
        return evidence("feature-" + feature.code(), feature.label() + "预测复盘", feature);
    }

    private String readRecommendations() {
        return evidence("recommendations", "单式和复式蓝球覆盖", Map.of(
            "recommendations", snapshot.recommendations(),
            "truncated", snapshot.recommendationsTruncated(),
            "inputCandidateStatus", "记录缺失，无法核实差值候选是否传入模型或推断模型内部取舍"));
    }

    private synchronized String evidence(String id, String label, Object facts) {
        issued.putIfAbsent(id, new EvidenceLink(id, label, "/review?period=" + snapshot.period()));
        try {
            return json.writeValueAsString(Map.of("evidenceId", id, "facts", facts));
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("复盘证据无法序列化", failure);
        }
    }

    public record EmptyQuery() { }

    public record FeatureQuery(@ToolParam(description = "特征代码，例如blueDelta、blueSize、redZones") String code) { }
}
