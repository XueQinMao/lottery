package com.my.project.application.feature.support;

import com.my.project.llm.bo.FeatureTrendKind;
import com.my.project.llm.bo.HybridRecommendationInput;
import com.my.project.llm.bo.HybridRecommendationInput.Forecast;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static com.my.project.llm.bo.FeatureTrendKind.*;

final class RecommendationConstraints {
    private static final int RED_COUNT = 6;
    private static final int MAX_RED = 33;
    private static final int MAX_BLUE = 16;
    private static final List<FeatureTrendKind> RED_FEATURES = List.of(
        RED_SUM, RED_SPAN, RED_ZONES, RED_ROAD, RED_PARITY, RED_SIZE, RED_PRIME,
        RED_HEAD, RED_TAIL, RED_ENDINGS, RED_TEMPERATURE);

    private RecommendationConstraints() { }

    static List<String> conflicts(HybridRecommendationInput input) {
        var forecasts = input.forecasts().stream().filter(forecast -> !forecast.values().isEmpty())
            .collect(Collectors.toMap(forecast -> FeatureTrendKind.fromCode(forecast.code()), Function.identity()));
        if (sumAndRoadConflict(forecasts)) {
            return List.of("红球和值候选除以3的余数与012路比候选推导出的余数没有交集");
        }

        var blueRules = forecasts.keySet().stream().filter(FeatureTrendKind::blue).toList();
        if (IntStream.rangeClosed(1, MAX_BLUE).noneMatch(blue -> matches(blueRules, forecasts, input, List.of(), blue))) {
            return List.of("蓝球候选条件无法同时满足");
        }
        var redRules = RED_FEATURES.stream().filter(forecasts::containsKey).toList();
        if (!redRules.isEmpty() && !findRedCombination(1, new ArrayList<>(RED_COUNT),
                reds -> matches(redRules, forecasts, input, reds, 0))) {
            return List.of("红球候选条件无法同时满足");
        }
        return List.of();
    }

    private static boolean sumAndRoadConflict(Map<FeatureTrendKind, Forecast> forecasts) {
        var sums = forecasts.get(RED_SUM);
        var roads = forecasts.get(RED_ROAD);
        if (sums == null || roads == null) {
            return false;
        }
        var sumRemainders = sums.values().stream()
            .map(sum -> Integer.parseInt(sum) % 3).collect(Collectors.toSet());
        return roads.values().stream().map(road -> road.split(":")).noneMatch(counts ->
            sumRemainders.contains((Integer.parseInt(counts[1]) + 2 * Integer.parseInt(counts[2])) % 3));
    }

    private static boolean matches(List<FeatureTrendKind> rules, Map<FeatureTrendKind, Forecast> forecasts,
            HybridRecommendationInput input, List<Integer> reds, int blue) {
        for (var kind : rules) {
            var actual = RecommendationFeatureHits.actual(kind, reds, blue, input.redTemperature(), input.blueTemperature());
            if (!forecasts.get(kind).values().contains(actual)) {
                return false;
            }
        }
        return true;
    }

    private static boolean findRedCombination(int start, List<Integer> reds, Predicate<List<Integer>> matches) {
        if (reds.size() == RED_COUNT) {
            return matches.test(reds);
        }
        int lastStart = MAX_RED - (RED_COUNT - reds.size()) + 1;
        for (int number = start; number <= lastStart; number++) {
            reds.add(number);
            if (findRedCombination(number + 1, reds, matches)) {
                return true;
            }
            reds.removeLast();
        }
        return false;
    }
}
