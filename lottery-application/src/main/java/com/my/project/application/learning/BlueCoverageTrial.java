package com.my.project.application.learning;

import com.alibaba.fastjson2.JSON;
import com.my.project.application.feature.support.RecommendationFeatureHits;
import com.my.project.llm.bo.FeatureTrendKind;
import com.my.project.llm.bo.HybridRecommendationInput;
import com.my.project.llm.bo.LotteryAdjustRespBo;

import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.Stream;

final class BlueCoverageTrial {
    static final String SCOPE = "blueCoverageV1";
    private static final int MAX_BLUE = 16;

    private BlueCoverageTrial() { }

    static LotteryAdjustRespBo propose(HybridRecommendationInput input, LotteryAdjustRespBo original) {
        var occupied = blues(original);
        var forecasts = input.forecasts().stream().filter(forecast -> !forecast.values().isEmpty())
            .filter(forecast -> FeatureTrendKind.fromCode(forecast.code()).blue()).toList();
        var unused = new ArrayDeque<>(IntStream.rangeClosed(1, MAX_BLUE)
            .filter(blue -> !occupied.contains(blue))
            .mapToObj(blue -> score(blue, input, forecasts))
            .sorted(Comparator.comparingInt(BlueCandidate::matches).reversed()
                .thenComparing(Comparator.comparingInt(BlueCandidate::mainHits).reversed())
                .thenComparingInt(BlueCandidate::number))
            .map(BlueCandidate::number).toList());

        var copy = JSON.parseObject(JSON.toJSONString(original), LotteryAdjustRespBo.class);
        var seen = new HashSet<Integer>();
        var pack = copy.getFinalRecommendation();
        // A complex blue ball covers multiple bets, so retain it before replacing duplicate single slots.
        if (pack != null && pack.getComplexTicket() != null) {
            seen.addAll(list(pack.getComplexTicket().getBlueBalls()));
        }
        for (var ticket : list(copy.getAdjustedTickets())) {
            var blue = ticket.getAdjustedBlueBall();
            if (blue != null && !seen.add(blue) && !unused.isEmpty()) {
                ticket.setAdjustedBlueBall(unused.removeFirst());
            }
        }
        if (pack != null) {
            for (var ticket : list(pack.getSingleTickets())) {
                var blue = ticket.getBlueBall();
                if (blue != null && !seen.add(blue) && !unused.isEmpty()) {
                    ticket.setBlueBall(unused.removeFirst());
                }
            }
        }
        return copy;
    }

    static Set<Integer> blues(LotteryAdjustRespBo recommendation) {
        var pack = recommendation.getFinalRecommendation();
        var adjusted = list(recommendation.getAdjustedTickets()).stream().map(ticket -> ticket.getAdjustedBlueBall());
        var singles = pack == null ? Stream.<Integer>empty() : list(pack.getSingleTickets()).stream().map(ticket -> ticket.getBlueBall());
        var complex = pack == null || pack.getComplexTicket() == null ? Stream.<Integer>empty()
            : list(pack.getComplexTicket().getBlueBalls()).stream();
        return new HashSet<>(Stream.of(adjusted, singles, complex).flatMap(stream -> stream)
            .filter(blue -> blue != null && blue >= 1 && blue <= MAX_BLUE).toList());
    }

    private static BlueCandidate score(int blue, HybridRecommendationInput input,
            List<HybridRecommendationInput.Forecast> forecasts) {
        int matches = 0;
        int mainHits = 0;
        for (var forecast : forecasts) {
            var kind = FeatureTrendKind.fromCode(forecast.code());
            var actual = RecommendationFeatureHits.actual(kind, List.of(), blue, null, input.blueTemperature());
            if (actual != null && forecast.values().contains(actual)) {
                matches++;
                if (forecast.values().getFirst().equals(actual)) {
                    mainHits++;
                }
            }
        }
        return new BlueCandidate(blue, matches, mainHits);
    }

    private static <T> List<T> list(List<T> values) {
        return values == null ? List.of() : values;
    }

    private record BlueCandidate(int number, int matches, int mainHits) { }
}
