package com.my.project.application.review;

import com.my.project.application.feature.support.RecommendationFeatureHits;
import com.my.project.application.review.DrawReview.Draw;
import com.my.project.application.review.RecommendationDiagnostics.FeatureUse;
import com.my.project.application.review.RecommendationDiagnostics.RedCoverage;
import com.my.project.llm.bo.FeatureTrendKind;
import com.my.project.llm.bo.HybridRecommendationInput;
import com.my.project.llm.bo.NumberTrendObservation.Ball;
import org.apache.commons.collections4.CollectionUtils;

import java.util.ArrayList;
import java.util.List;

public record RecommendationLossAnalysis(List<Item> items) {
    public record Item(String id, String kind, String label, String value, String stage,
                       String reason, List<String> evidence, List<String> conflictIds) { }

    static RecommendationLossAnalysis analyze(Draw draw, HybridRecommendationInput input, RedCoverage reds,
            List<Integer> coveredBlues, List<FeatureUse> features, FeatureConflictReport conflicts) {
        var items = new ArrayList<Item>();
        if (reds.drawnRedsInTrendNotSelected() != null) {
            for (int number : reds.drawnRedsInTrendNotSelected()) {
                var evidence = new ArrayList<String>();
                evidence.add("原始走势候选包含该号码，最终全部单式和复式均未选入。");
                addKillReference(input, "red", number, evidence);
                items.add(new Item("red-" + number, "RED_NUMBER", "红球走势候选", "%02d".formatted(number),
                    "走势候选 → 全部票组", "已确认在组票环节遗漏；原始推荐未记录逐号舍弃原因。",
                    List.copyOf(evidence), List.of()));
            }
        }
        if (!coveredBlues.contains(draw.blue())) {
            items.add(blueLoss(draw.blue(), input, coveredBlues));
        }
        items.addAll(features.stream().filter(feature -> feature.comparableSingles() > 0 && feature.singleWithDrawValue() == 0)
            .map(feature -> featureLoss(feature, conflicts)).toList());
        return new RecommendationLossAnalysis(List.copyOf(items));
    }

    private static Item blueLoss(int number, HybridRecommendationInput input, List<Integer> coveredBlues) {
        var evidence = new ArrayList<String>();
        evidence.add("最终票组覆盖蓝球 %s，未包含开奖蓝球 %02d。".formatted(
            coveredBlues.stream().map(value -> "%02d".formatted(value)).toList(), number));
        if (input == null) {
            return new Item("blue-" + number, "BLUE_NUMBER", "开奖蓝球", "%02d".formatted(number),
                "候选来源待核实 → 全部票组", "原始请求缺失，无法核实候选来源和模型取舍原因。",
                List.copyOf(evidence), List.of());
        }
        int deltaRank = input.blueDeltaCandidates() == null ? 0 : input.blueDeltaCandidates().indexOf(number) + 1;
        boolean inTrend = input.numberTrendObservations() != null && input.numberTrendObservations().stream()
            .anyMatch(item -> item.ball() == Ball.BLUE && item.number() == number);
        if (deltaRank > 0) {
            evidence.add("原始请求的差值候选第 %d 位为 %02d。".formatted(deltaRank, number));
        }
        if (inTrend) {
            evidence.add("原始号码走势候选包含该蓝球。");
        }
        boolean sourceRecorded = input.blueDeltaCandidates() != null || input.numberTrendObservations() != null;
        if (deltaRank == 0 && !inTrend) {
            evidence.add(sourceRecorded ? "已保存的差值或号码走势候选中未找到该蓝球；特征候选匹配情况需另行核对。"
                : "原始请求未保存差值或号码走势候选，无法核实该蓝球是否曾进入号码候选。");
        }
        addBlueAttributes(number, input, evidence);
        addKillReference(input, "blue", number, evidence);
        return new Item("blue-" + number, "BLUE_NUMBER", "开奖蓝球", "%02d".formatted(number),
            deltaRank > 0 || inTrend ? "蓝球候选 → 全部票组"
                : sourceRecorded ? "已记录号码候选未包含 → 全部票组" : "候选来源待核实 → 全部票组",
            "已确认最终票组未覆盖；原始推荐未记录该蓝球的具体舍弃原因。", List.copyOf(evidence), List.of());
    }

    private static void addBlueAttributes(int number, HybridRecommendationInput input, List<String> evidence) {
        if (input.forecasts() == null) {
            return;
        }
        for (var forecast : input.forecasts()) {
            if (forecast == null || CollectionUtils.isEmpty(forecast.values())) {
                continue;
            }
            var kind = java.util.Arrays.stream(FeatureTrendKind.values())
                .filter(value -> value.code().equals(forecast.code())).findFirst().orElse(null);
            if (kind == null || !kind.blue() || kind == FeatureTrendKind.BLUE_DELTA) {
                continue;
            }
            var actual = RecommendationFeatureHits.actual(kind, List.of(), number, null, input.blueTemperature());
            if (actual == null) {
                continue;
            }
            int rank = forecast.values().indexOf(actual) + 1;
            String match = rank == 0 ? "未进入该特征候选" : rank == 1 ? "符合主推" : "符合备选第 " + (rank - 1) + " 位";
            evidence.add("%s实际为%s，%s。".formatted(kind.label(), actual, match));
        }
    }

    private static Item featureLoss(FeatureUse feature, FeatureConflictReport conflicts) {
        String rank = feature.drawRank() == 1 ? "主推" : "备选第 " + (feature.drawRank() - 1) + " 位";
        var evidence = new ArrayList<String>();
        evidence.add("开奖实际值为%s，已命中原始预测的%s。".formatted(feature.drawValue(), rank));
        evidence.add("采用该实际值的单式为 0 / %d 组；采用主推 %d 组，采用备选 %d 组。".formatted(
            feature.comparableSingles(), feature.singleMainHits(), feature.singleAlternateHits()));
        var related = conflicts == null ? List.<FeatureConflictReport.Conflict>of() : conflicts.conflicts().stream()
            .filter(conflict -> conflict.featureCodes().contains(feature.code())).toList();
        if (!related.isEmpty()) {
            evidence.add("原始输入中该特征涉及 %d 项条件冲突；冲突是核查线索，不能证明模型因此放弃该值。".formatted(related.size()));
        }
        return new Item("feature-" + feature.code(), "FEATURE", feature.label(), feature.drawValue(),
            "命中特征候选 → 单式票", "已确认命中的特征值未被单式覆盖；原始推荐未记录具体取舍原因。",
            List.copyOf(evidence), related.stream().map(FeatureConflictReport.Conflict::id).toList());
    }

    private static void addKillReference(HybridRecommendationInput input, String color, int number, List<String> evidence) {
        if (input != null && input.killSuggestions() != null
                && CollectionUtils.emptyIfNull(input.killSuggestions().get(color)).contains(number)) {
            evidence.add("该号码同时出现在原始杀号软参考中；软参考允许被选入，不能据此认定为排除原因。");
        }
    }
}
