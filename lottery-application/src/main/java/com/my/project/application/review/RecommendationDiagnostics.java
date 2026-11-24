package com.my.project.application.review;

import com.my.project.application.feature.support.RecommendationFeatureHits;
import com.my.project.application.review.DrawReview.Draw;
import com.my.project.application.review.DrawReview.Recommendation;
import com.my.project.application.review.DrawReview.RedTrend;
import com.my.project.application.review.DrawReview.Ticket;
import com.my.project.application.review.DrawReview.TicketKind;
import com.my.project.application.review.DrawReview.TicketResult;
import com.my.project.application.support.SsqCombinationUtils;
import com.my.project.llm.bo.FeatureTrendKind;
import com.my.project.llm.bo.HybridRecommendationInput;
import com.my.project.llm.bo.HybridRecommendationInput.Forecast;

import java.time.Instant;
import java.util.BitSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;

public record RecommendationDiagnostics(String fileName, String llmCallLogId, Instant generatedAt,
    boolean originalInputAvailable, long totalBets, long duplicateBets, long winningBets,
    int singleGroups, Map<Integer, Long> singleBlueCounts, List<Integer> coveredBlues,
    boolean drawnBlueCovered, RedCoverage redCoverage, List<FeatureUse> features,
    FeatureConflictReport featureConflicts, RecommendationLossAnalysis lossAnalysis) {

    private static final int RED_BALLS_PER_BET = 6;
    private static final int BLUE_BALL_COUNT = 16;

    static RecommendationDiagnostics analyze(Draw draw, Recommendation recommendation,
                                              HybridRecommendationInput input, RedTrend trend) {
        var groups = recommendation.tickets().stream().map(Ticket::result).toList();
        var singles = recommendation.tickets().stream()
            .filter(ticket -> ticket.kind() != TicketKind.COMPLEX).map(Ticket::result).toList();
        var coveredBlues = groups.stream().flatMap(group -> group.blues().stream()).distinct().sorted().toList();
        var blueCounts = singles.stream().map(ticket -> ticket.blues().getFirst()).collect(
            Collectors.groupingBy(Function.identity(), TreeMap::new, Collectors.counting()));
        var features = input == null || input.forecasts() == null ? List.<FeatureUse>of()
            : input.forecasts().stream().flatMap(forecast -> featureUse(draw, singles, input, forecast).stream()).toList();
        var redCoverage = redCoverage(draw, groups, trend);
        var conflicts = FeatureConflictReport.analyze(input);
        return new RecommendationDiagnostics(recommendation.fileName(), recommendation.llmCallLogId(),
            recommendation.generatedAt(), input != null && input.forecasts() != null, recommendation.totalBets(),
            duplicateBets(groups, recommendation.totalBets()), recommendation.winningBets(), singles.size(),
            blueCounts, coveredBlues, coveredBlues.contains(draw.blue()), redCoverage, features, conflicts,
            RecommendationLossAnalysis.analyze(draw, input, redCoverage, coveredBlues, features, conflicts));
    }

    public record RedCoverage(List<Integer> drawnRedsSelected, List<Integer> drawnRedsOutsideTrend,
                              List<Integer> drawnRedsInTrendNotSelected, int bestRedHits) { }

    public record FeatureUse(String code, String label, String drawValue, int drawRank, List<String> candidates,
                             int comparableSingles, long singleMainHits, long singleAlternateHits,
                             long singleWithDrawValue) { }

    private static RedCoverage redCoverage(Draw draw, List<TicketResult> groups, RedTrend trend) {
        var selected = groups.stream().flatMap(group -> group.redHits().stream()).distinct().sorted().toList();
        int best = groups.stream().mapToInt(group -> Math.min(RED_BALLS_PER_BET, group.redHits().size())).max().orElse(0);
        if (trend == null) return new RedCoverage(selected, null, null, best);
        var outside = draw.reds().stream().filter(number -> !trend.hits().contains(number)).toList();
        var notSelected = trend.hits().stream().filter(number -> !selected.contains(number)).sorted().toList();
        return new RedCoverage(selected, outside, notSelected, best);
    }

    private static Optional<FeatureUse> featureUse(Draw draw, List<TicketResult> singles,
            HybridRecommendationInput input, Forecast forecast) {
        if (forecast == null || forecast.values() == null || forecast.values().isEmpty()) {
            return Optional.empty();
        }
        FeatureTrendKind kind;
        try {
            kind = FeatureTrendKind.fromCode(forecast.code());
        } catch (IllegalArgumentException unknownFeature) {
            return Optional.empty();
        }
        var actual = RecommendationFeatureHits.actual(kind, draw.reds(), draw.blue(),
            input.redTemperature(), input.blueTemperature());
        int rank = actual == null ? 0 : forecast.values().indexOf(actual) + 1;
        if (rank == 0) return Optional.empty();
        var values = singles.stream().map(ticket -> RecommendationFeatureHits.actual(kind, ticket.reds(),
            ticket.blues().getFirst(), input.redTemperature(), input.blueTemperature()))
            .filter(Objects::nonNull).toList();
        String main = forecast.values().getFirst();
        long mainHits = values.stream().filter(value -> value.equals(main)).count();
        long alternateHits = values.stream().filter(value -> !value.equals(main) && forecast.values().contains(value)).count();
        long actualMatches = values.stream().filter(actual::equals).count();
        return Optional.of(new FeatureUse(kind.code(), (kind.blue() ? "蓝球" : "红球") + kind.label(),
            actual, rank, forecast.values(), values.size(), mainHits, alternateHits, actualMatches));
    }

    private static long duplicateBets(List<TicketResult> groups, long totalBets) {
        var seen = new BitSet();
        for (var group : groups) {
            collectBets(group, 0, 0, 0, seen);
        }
        return totalBets - seen.cardinality();
    }

    private static void collectBets(TicketResult group, int start, int selected, int redIndex, BitSet seen) {
        if (selected == RED_BALLS_PER_BET) {
            for (int blue : group.blues()) {
                seen.set(redIndex * BLUE_BALL_COUNT + blue - 1);
            }
            return;
        }
        int remaining = RED_BALLS_PER_BET - selected;
        for (int i = start; i <= group.reds().size() - remaining; i++) {
            // Sorted red balls have a unique combinatorial rank, independent of their containing group.
            int available = group.reds().get(i) - 1;
            int picked = selected + 1;
            int nextIndex = available < picked ? redIndex
                : redIndex + (int) SsqCombinationUtils.combination(available, picked);
            collectBets(group, i + 1, picked, nextIndex, seen);
        }
    }
}
