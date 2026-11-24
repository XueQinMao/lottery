package com.my.project.application.review;

import com.alibaba.fastjson2.JSON;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.my.project.application.feature.support.RecommendationFeatureHits;
import com.my.project.llm.bo.FeatureTrendKind;
import com.my.project.llm.bo.HybridRecommendationInput;
import com.my.project.llm.bo.HybridRecommendationInput.Forecast;
import com.my.project.llm.bo.HybridRecommendationInput.TemperaturePool;
import org.apache.commons.collections4.CollectionUtils;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

public record FeatureConflictReport(List<Feature> features, List<Conflict> conflicts, List<String> uncheckedFeatures) {
    private static final Cache<String, FeatureConflictReport> CACHE = Caffeine.newBuilder()
        .maximumSize(128).expireAfterAccess(Duration.ofMinutes(30)).build();

    public record Feature(String code, String label, boolean blue, List<String> candidates, boolean checked) { }
    public record Choice(String code, String label, String value, boolean alternate) { }
    public record Conflict(String id, boolean blue, String status, List<String> featureCodes,
                           String message, List<Choice> resolution) { }

    static FeatureConflictReport analyze(HybridRecommendationInput input) {
        if (input == null || input.forecasts() == null) {
            return null;
        }
        String key = JSON.toJSONString(new ConflictInput(input.forecasts(), input.redTemperature(), input.blueTemperature()));
        return CACHE.get(key, ignored -> calculate(input));
    }

    private record ConflictInput(List<Forecast> forecasts, TemperaturePool redTemperature, TemperaturePool blueTemperature) { }

    private static FeatureConflictReport calculate(HybridRecommendationInput input) {
        var features = new ArrayList<Feature>();
        var rules = new ArrayList<Rule>();
        var unchecked = new ArrayList<String>();
        for (var forecast : input.forecasts()) {
            if (forecast == null || CollectionUtils.isEmpty(forecast.values())) {
                continue;
            }
            try {
                var kind = FeatureTrendKind.fromCode(forecast.code());
                String label = (kind.blue() ? "蓝球" : "红球") + kind.label();
                boolean checked = canCheck(kind, input);
                features.add(new Feature(kind.code(), label, kind.blue(), List.copyOf(forecast.values()), checked));
                if (checked) {
                    rules.add(new Rule(kind, forecast));
                } else {
                    unchecked.add(label);
                }
            } catch (IllegalArgumentException unknownFeature) {
                unchecked.add(forecast.label());
            }
        }
        var conflicts = new ArrayList<Conflict>();
        for (boolean blue : List.of(false, true)) {
            var group = rules.stream().filter(rule -> rule.kind().blue() == blue).toList();
            if (!group.isEmpty()) {
                conflicts.addAll(new Compatibility(group, input, blue).analyze());
            }
        }
        return new FeatureConflictReport(List.copyOf(features), List.copyOf(conflicts), List.copyOf(unchecked));
    }

    private static boolean canCheck(FeatureTrendKind kind, HybridRecommendationInput input) {
        return switch (kind) {
            case RED_TEMPERATURE -> input.redTemperature() != null;
            case BLUE_TEMPERATURE -> input.blueTemperature() != null;
            case BLUE_DELTA -> false;
            default -> true;
        };
    }

    private record Rule(FeatureTrendKind kind, Forecast forecast) {
        String actual(List<Integer> reds, int blue, HybridRecommendationInput input) {
            return RecommendationFeatureHits.actual(kind, reds, blue, input.redTemperature(), input.blueTemperature());
        }

        String label() {
            return (kind.blue() ? "蓝球" : "红球") + kind.label();
        }
    }

    private static final class Compatibility {
        private final List<Rule> rules;
        private final HybridRecommendationInput input;
        private final boolean blue;
        private final boolean[] mainPossible;
        private final List<List<Integer>> candidateExamples;
        private final int fullMask;
        private final RedFeatureMatcher redMatcher;

        private Compatibility(List<Rule> rules, HybridRecommendationInput input, boolean blue) {
            this.rules = rules;
            this.input = input;
            this.blue = blue;
            int size = 1 << rules.size();
            mainPossible = new boolean[size];
            candidateExamples = new ArrayList<>(Collections.nCopies(size, null));
            fullMask = size - 1;
            redMatcher = blue ? null : new RedFeatureMatcher(rules.stream().map(Rule::forecast).toList(), input.redTemperature());
        }

        private List<Conflict> analyze() {
            if (blue) {
                for (int number = 1; number <= 16; number++) {
                    record(List.of(), number);
                }
            } else {
                enumerateReds(1, 0, new int[6]);
            }
            // 同一号码满足的特征集合，也证明其所有子集可行。每种颜色只枚举一次号码空间。
            for (int bit = 1; bit <= fullMask; bit <<= 1) {
                for (int mask = 0; mask <= fullMask; mask++) {
                    if ((mask & bit) != 0) {
                        continue;
                    }
                    mainPossible[mask] |= mainPossible[mask | bit];
                    if (candidateExamples.get(mask) == null) {
                        candidateExamples.set(mask, candidateExamples.get(mask | bit));
                    }
                }
            }
            var conflicts = new ArrayList<Conflict>();
            for (int mask = 1; mask <= fullMask; mask++) {
                if (minimalConflict(mask, false)) {
                    conflicts.add(conflict(mask, "CANDIDATE_CONFLICT"));
                } else if (minimalConflict(mask, true) && candidateExamples.get(mask) != null) {
                    conflicts.add(conflict(mask, "MAIN_CONFLICT"));
                }
            }
            return conflicts;
        }

        private boolean enumerateReds(int start, int selected, int[] reds) {
            if (selected == 6) {
                long matches = redMatcher.match(reds);
                int mainMask = (int) (matches >>> 32);
                int candidateMask = (int) matches;
                mainPossible[mainMask] = true;
                if (candidateExamples.get(candidateMask) == null) {
                    candidateExamples.set(candidateMask, IntStream.of(reds).boxed().toList());
                }
                return mainPossible[fullMask];
            }
            int last = 33 - (6 - selected) + 1;
            for (int number = start; number <= last; number++) {
                reds[selected] = number;
                boolean allMainCompatible = enumerateReds(number + 1, selected + 1, reds);
                if (allMainCompatible) {
                    return true;
                }
            }
            return false;
        }

        private void record(List<Integer> reds, int number) {
            int mainMask = 0;
            int candidateMask = 0;
            for (int index = 0; index < rules.size(); index++) {
                var rule = rules.get(index);
                String actual = rule.actual(reds, number, input);
                int rank = rule.forecast().values().indexOf(actual);
                if (rank == 0) {
                    mainMask |= 1 << index;
                }
                if (rank >= 0) {
                    candidateMask |= 1 << index;
                }
            }
            mainPossible[mainMask] = true;
            if (candidateExamples.get(candidateMask) == null) {
                candidateExamples.set(candidateMask, blue ? List.of(number) : List.copyOf(reds));
            }
        }

        private boolean minimalConflict(int mask, boolean main) {
            if (possible(mask, main)) {
                return false;
            }
            for (int bit = 1; bit <= mask; bit <<= 1) {
                if ((mask & bit) != 0 && !possible(mask ^ bit, main)) {
                    return false;
                }
            }
            return true;
        }

        private boolean possible(int mask, boolean main) {
            return main ? mainPossible[mask] : candidateExamples.get(mask) != null;
        }

        private Conflict conflict(int mask, String status) {
            var members = IntStream.range(0, rules.size()).filter(index -> (mask & 1 << index) != 0)
                .mapToObj(rules::get).toList();
            boolean main = "MAIN_CONFLICT".equals(status);
            String conditions = members.stream().map(rule -> rule.label() + (main
                ? "主推“" + rule.forecast().values().getFirst() + "”"
                : "候选“" + String.join("、", rule.forecast().values()) + "”")).collect(Collectors.joining("、"));
            var example = candidateExamples.get(mask);
            var resolution = example == null ? List.<Choice>of() : members.stream().map(rule -> {
                String value = rule.actual(blue ? List.of() : example, blue ? example.getFirst() : 0, input);
                return new Choice(rule.kind().code(), rule.label(), value,
                    !rule.forecast().values().getFirst().equals(value));
            }).toList();
            return new Conflict((blue ? "blue-" : "red-") + mask, blue, status,
                members.stream().map(rule -> rule.kind().code()).toList(),
                conditions + "无法同时成立。", resolution);
        }
    }
}
