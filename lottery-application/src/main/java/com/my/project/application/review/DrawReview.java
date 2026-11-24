package com.my.project.application.review;

import com.my.project.application.learning.LearningReport;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.IntStream;

public record DrawReview(Draw draw, FeatureSummary featureSummary, List<Feature> features,
                         List<Recommendation> recommendations, LearningReport learning) {

    public DrawReview(Draw draw, FeatureSummary featureSummary, List<Feature> features, List<Recommendation> recommendations) {
        this(draw, featureSummary, features, recommendations, null);
    }

    public DrawReview withLearning(LearningReport report) {
        return new DrawReview(draw, featureSummary, features, recommendations, report);
    }

    public record Draw(String period, LocalDate openDate, List<Integer> reds, int blue) { }

    public enum FeatureStatus { MAIN_HIT, ALTERNATE_HIT, MISS, NOT_PREDICTED, NO_ACTUAL }

    public record Feature(String code, String label, boolean blue, String actual, List<String> candidates,
                          Integer matchedRank, FeatureStatus status, String sourcePeriod, String model,
                          Instant generatedAt) { }

    public record FeatureSummary(int mainHits, int alternateHits, int misses, int notPredicted, int noActual) { }

    public record Recommendation(String fileName, Instant generatedAt, String sourcePeriod,
                                 List<Ticket> tickets, long totalBets, long winningBets, int bestPrize,
                                 RedTrend redTrend, String llmCallLogId, String llmModel) {
        public Recommendation withLlmCall(String id, String model) {
            return new Recommendation(fileName, generatedAt, sourcePeriod, tickets, totalBets, winningBets,
                bestPrize, redTrend, id, model);
        }

        public Recommendation withReportDetails(Recommendation report) {
            var restored = tickets;
            if (tickets.size() == report.tickets.size()) {
                restored = IntStream.range(0, tickets.size()).mapToObj(index -> {
                    var ticket = tickets.get(index);
                    var saved = report.tickets.get(index);
                    return ticket.featureMatch() == null && ticket.kind() == saved.kind()
                        && ticket.result().equals(saved.result()) ? ticket.withFeatureMatch(saved.featureMatch()) : ticket;
                }).toList();
            }
            return new Recommendation(fileName, generatedAt, sourcePeriod, restored, totalBets, winningBets, bestPrize,
                redTrend == null ? report.redTrend : redTrend,
                llmCallLogId == null ? report.llmCallLogId : llmCallLogId, llmModel);
        }
    }

    public record RedTrend(List<Integer> candidates, List<Integer> hits) {
        public RedTrend {
            candidates = List.copyOf(candidates);
            hits = List.copyOf(hits);
        }
    }

    public enum TicketKind { OPTIMIZED, RECOMMENDED, FULL_MATCH, SINGLE, COMPLEX }

    public record Ticket(TicketKind kind, String label, TicketResult result, TicketResult original,
                         FeatureMatch featureMatch) {
        public Ticket(TicketKind kind, String label, TicketResult result, TicketResult original) {
            this(kind, label, result, original, null);
        }

        public Ticket withFeatureMatch(FeatureMatch match) {
            return new Ticket(kind, label, result, original, match);
        }
    }

    public record FeatureMatch(Integer mainHits, Integer alternateHits, Integer misses) { }

    public record TicketResult(List<Integer> reds, List<Integer> blues, List<Integer> redHits,
                               boolean blueHit, long totalBets, long winningBets, int bestPrize,
                               List<PrizeCount> prizes) { }

    public record PrizeCount(int level, long bets) { }
}
