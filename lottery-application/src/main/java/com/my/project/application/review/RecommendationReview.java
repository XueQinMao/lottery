package com.my.project.application.review;

import com.my.project.application.enums.PrizeLevelEnum;
import com.my.project.application.review.DrawReview.Draw;
import com.my.project.application.review.DrawReview.FeatureMatch;
import com.my.project.application.review.DrawReview.PrizeCount;
import com.my.project.application.review.DrawReview.Recommendation;
import com.my.project.application.review.DrawReview.RedTrend;
import com.my.project.application.review.DrawReview.Ticket;
import com.my.project.application.review.DrawReview.TicketKind;
import com.my.project.application.review.DrawReview.TicketResult;
import com.my.project.application.support.SsqCombinationUtils;
import com.my.project.infrastructure.persistence.entity.NumberRecord;
import com.my.project.infrastructure.persistence.mapper.LlmCallLogMapper.ReviewCall;
import com.my.project.llm.bo.HybridRecommendationInput;
import com.my.project.llm.bo.LotteryAdjustRespBo.AdjustedTicket;
import com.my.project.llm.bo.LotteryAdjustViewBo;
import com.my.project.llm.bo.LotteryAdjustViewBo.FeatureHitSummary;
import com.my.project.llm.bo.NumberTrendObservation;
import com.my.project.llm.bo.NumberTrendObservation.Ball;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;

public final class RecommendationReview {
    private static final int RED_COUNT = 6;
    private static final int MAX_RED = 33;
    private static final int MAX_BLUE = 16;

    private RecommendationReview() { }

    public static Optional<Recommendation> evaluate(Draw draw, LotteryAdjustViewBo report) {
        var tickets = new ArrayList<Ticket>();
        if (report.getAdjustedTickets() != null) {
            for (int index = 0; index < report.getAdjustedTickets().size(); index++) {
                var match = featureMatch(report.getAdjustedTicketHits(), index);
                adjusted(draw, report.getAdjustedTickets().get(index))
                    .map(ticket -> ticket.withFeatureMatch(match)).ifPresent(tickets::add);
            }
        }
        var finalRecommendation = report.getFinalRecommendation();
        if (finalRecommendation != null) {
            if (finalRecommendation.getSingleTickets() != null) {
                for (var ticket : finalRecommendation.getSingleTickets()) {
                    if (ticket == null) continue;
                    single(draw, ticket.getRedBalls(), ticket.getBlueBall())
                        .map(result -> new Ticket(TicketKind.SINGLE, ticket.getName(), result, null))
                        .ifPresent(tickets::add);
                }
            }
            var complex = finalRecommendation.getComplexTicket();
            if (complex != null && valid(complex.getRedBalls(), RED_COUNT, MAX_RED)
                && valid(complex.getBlueBalls(), 1, MAX_BLUE)) {
                tickets.add(new Ticket(TicketKind.COMPLEX, complex.getName(),
                    evaluateNumbers(draw, complex.getRedBalls(), complex.getBlueBalls()), null));
            }
        }
        return summarize(tickets, report.getFileName(), report.getGeneratedAt(), report.getSourcePeriod(),
            redTrend(draw, report), report.getLlmCallLogId(), null);
    }

    static Optional<Recommendation> evaluate(Draw draw, ReviewCall call, List<NumberRecord> rows) {
        var tickets = rows.stream().flatMap(row -> storedTicket(draw, row).stream()).toList();
        return summarize(tickets, null, call.finishedAt(), null, null, call.id().toString(), call.modelName());
    }

    private static Optional<Recommendation> summarize(List<Ticket> tickets, String fileName, Instant generatedAt,
            String sourcePeriod, RedTrend trend, String callLogId, String modelName) {
        if (tickets.isEmpty()) return Optional.empty();

        long totalBets = tickets.stream().mapToLong(ticket -> ticket.result().totalBets()).sum();
        long winningBets = tickets.stream().mapToLong(ticket -> ticket.result().winningBets()).sum();
        int bestPrize = tickets.stream().mapToInt(ticket -> ticket.result().bestPrize())
            .filter(level -> level > 0).min().orElse(0);
        return Optional.of(new Recommendation(fileName, generatedAt, sourcePeriod,
            List.copyOf(tickets), totalBets, winningBets, bestPrize, trend, callLogId, modelName));
    }

    private static FeatureMatch featureMatch(List<FeatureHitSummary> hits, int index) {
        if (hits == null || index >= hits.size() || hits.get(index) == null) {
            return null;
        }
        var summary = hits.get(index);
        return new FeatureMatch(summary.getMainHitCount(), summary.getAltHitCount(), summary.getMissCount());
    }

    private static Optional<Ticket> storedTicket(Draw draw, NumberRecord row) {
        int position = row.getLlmTicketIndex();
        var reds = parseNumbers(row.getRedBalls());
        var blues = parseNumbers(row.getBlueBalls());
        if (position == HybridRecommendationInput.SINGLE_COUNT + 1) {
            if (!valid(reds, RED_COUNT, MAX_RED) || !valid(blues, 1, MAX_BLUE)) {
                return Optional.empty();
            }
            return Optional.of(new Ticket(TicketKind.COMPLEX, null, evaluateNumbers(draw, reds, blues), null));
        }
        if (blues.size() != 1 || position < 1 || position > HybridRecommendationInput.SINGLE_COUNT) {
            return Optional.empty();
        }
        var originalBlues = parseNumbers(row.getOriBlueBall());
        var original = originalBlues.size() == 1
            ? single(draw, parseNumbers(row.getOriRedBalls()), originalBlues.getFirst()).orElse(null) : null;
        var kind = position == 1 ? TicketKind.OPTIMIZED
            : position <= 1 + HybridRecommendationInput.RECOMMENDED_COUNT ? TicketKind.RECOMMENDED : TicketKind.FULL_MATCH;
        return single(draw, reds, blues.getFirst()).map(result -> new Ticket(kind, null, result, original));
    }

    private static List<Integer> parseNumbers(String numbers) {
        if (numbers == null || numbers.isBlank()) {
            return List.of();
        }
        try {
            return Arrays.stream(numbers.split(",", -1)).map(String::strip).map(Integer::valueOf).toList();
        } catch (NumberFormatException invalid) {
            return List.of();
        }
    }

    static RedTrend redTrend(Draw draw, LotteryAdjustViewBo report) {
        var observations = report.getNumberTrendObservations();
        if (observations == null) return null;
        var candidates = observations.stream().filter(Objects::nonNull)
            .filter(observation -> observation.ball() == Ball.RED)
            .map(NumberTrendObservation::number).filter(number -> number >= 1 && number <= MAX_RED)
            .distinct().toList();
        return new RedTrend(candidates, candidates.stream().filter(draw.reds()::contains).toList());
    }

    private static Optional<Ticket> adjusted(Draw draw, AdjustedTicket ticket) {
        if (ticket == null) return Optional.empty();
        var original = single(draw, ticket.getOriginalRedBalls(), ticket.getOriginalBlueBall()).orElse(null);
        var kind = ticket.getCategory() == null ? (original == null ? TicketKind.SINGLE : TicketKind.OPTIMIZED)
            : TicketKind.valueOf(ticket.getCategory().name());
        return single(draw, ticket.getAdjustedRedBalls(), ticket.getAdjustedBlueBall())
            .map(result -> new Ticket(kind, null, result, original));
    }

    private static Optional<TicketResult> single(Draw draw, List<Integer> reds, Integer blue) {
        if (reds == null || reds.size() != RED_COUNT || !valid(reds, RED_COUNT, MAX_RED)
            || blue == null || blue < 1 || blue > MAX_BLUE) return Optional.empty();
        return Optional.of(evaluateNumbers(draw, reds, List.of(blue)));
    }

    private static boolean valid(List<Integer> numbers, int minSize, int maxNumber) {
        return numbers != null && numbers.size() >= minSize && numbers.size() <= maxNumber
            && numbers.stream().allMatch(number -> number != null && number >= 1 && number <= maxNumber)
            && numbers.stream().distinct().count() == numbers.size();
    }

    private static TicketResult evaluateNumbers(Draw draw, List<Integer> reds, List<Integer> blues) {
        var sortedReds = reds.stream().sorted().toList();
        var sortedBlues = blues.stream().sorted().toList();
        var redHits = sortedReds.stream().filter(draw.reds()::contains).toList();
        boolean blueHit = blues.contains(draw.blue());
        int matchingReds = redHits.size();
        Map<Integer, Long> prizeBets = new TreeMap<>();
        for (int hits = 0; hits <= matchingReds; hits++) {
            long combinations = choose(matchingReds, hits) * choose(reds.size() - matchingReds, RED_COUNT - hits);
            if (blueHit) countPrize(prizeBets, hits, true, combinations);
            countPrize(prizeBets, hits, false, combinations * (blues.size() - (blueHit ? 1 : 0)));
        }
        var prizes = prizeBets.entrySet().stream().map(entry -> new PrizeCount(entry.getKey(), entry.getValue())).toList();
        return new TicketResult(sortedReds, sortedBlues, redHits, blueHit, choose(reds.size(), RED_COUNT) * blues.size(),
            prizes.stream().mapToLong(PrizeCount::bets).sum(), prizes.isEmpty() ? 0 : prizes.getFirst().level(), prizes);
    }

    private static long choose(int numbers, int picks) {
        return picks > numbers ? 0 : SsqCombinationUtils.combination(numbers, picks);
    }

    private static void countPrize(Map<Integer, Long> prizeBets, int redHits, boolean blueHit, long bets) {
        if (bets == 0) return;
        var prize = PrizeLevelEnum.checkPrize(redHits, blueHit);
        if (prize.isHit()) prizeBets.merge(prize.getLevel(), bets, Long::sum);
    }
}
