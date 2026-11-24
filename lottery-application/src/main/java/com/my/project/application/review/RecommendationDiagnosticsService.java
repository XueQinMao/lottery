package com.my.project.application.review;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.my.project.application.learning.DrawDeadline;
import com.my.project.application.review.DrawReview.Draw;
import com.my.project.application.review.DrawReview.Recommendation;
import com.my.project.application.review.DrawReview.RedTrend;
import com.my.project.infrastructure.persistence.repository.LlmCallLogRepository;
import com.my.project.llm.bo.HybridRecommendationInput;
import com.my.project.llm.bo.NumberTrendObservation.Ball;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

@Slf4j
@Service
@RequiredArgsConstructor
public class RecommendationDiagnosticsService {
    private static final ObjectMapper JSON = new ObjectMapper()
        .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    private final DrawReviewService reviews;
    private final LlmCallLogRepository calls;

    public Optional<PeriodDiagnostics> find(String period) {
        return reviews.find(period).map(review -> {
            var draw = review.draw();
            long samplePeriods = calls.findReviewSamples(draw.openDate()).stream()
                .filter(sample -> sample.firstFinishedAt().isBefore(DrawDeadline.at(sample.openDate())))
                .count();
            var recommendations = review.recommendations().stream()
                .map(recommendation -> analyze(draw, recommendation)).toList();
            return new PeriodDiagnostics(draw.period(), samplePeriods, recommendations);
        });
    }

    private RecommendationDiagnostics analyze(Draw draw, Recommendation recommendation) {
        var input = originalInput(draw, recommendation.llmCallLogId()).orElse(null);
        var trend = input == null || input.numberTrendObservations() == null ? recommendation.redTrend()
            : redTrend(draw, input);
        return RecommendationDiagnostics.analyze(draw, recommendation, input, trend);
    }

    private Optional<HybridRecommendationInput> originalInput(Draw draw, String callId) {
        if (callId == null) return Optional.empty();
        try {
            return calls.findById(Long.parseLong(callId))
                .filter(row -> "SUCCESS".equals(row.getStatus()) && row.getFinishedAt() != null
                    && row.getFinishedAt().isBefore(DrawDeadline.at(draw.openDate())))
                .map(row -> row.getRequestBody())
                .flatMap(request -> parseInput(request, draw.period(), callId));
        } catch (NumberFormatException invalidId) {
            log.debug("复盘归因调用记录 ID 无效 period={} callId={}", draw.period(), callId);
            return Optional.empty();
        }
    }

    private static Optional<HybridRecommendationInput> parseInput(String request, String period, String callId) {
        try {
            var root = JSON.readTree(request);
            if (root == null) return Optional.empty();
            var messages = root.path("input").path("messages");
            if (messages.isMissingNode()) messages = root.path("messages");
            for (JsonNode message : messages) {
                var content = message.path("content");
                if ("user".equals(message.path("role").asText()) && content.isTextual()) {
                    var input = JSON.readValue(content.asText(), HybridRecommendationInput.class);
                    return Optional.ofNullable(input).filter(value -> period.equals(value.targetPeriod()));
                }
            }
        } catch (JsonProcessingException invalid) {
            log.debug("复盘归因原始请求无法读取 period={} callId={}", period, callId);
        }
        return Optional.empty();
    }

    private static RedTrend redTrend(Draw draw, HybridRecommendationInput input) {
        var candidates = input.numberTrendObservations().stream().filter(Objects::nonNull)
            .filter(observation -> observation.ball() == Ball.RED)
            .map(observation -> observation.number()).filter(number -> number >= 1 && number <= 33)
            .distinct().toList();
        return new RedTrend(candidates, draw.reds().stream().filter(candidates::contains).toList());
    }

    public record PeriodDiagnostics(String period, long samplePeriods, List<RecommendationDiagnostics> recommendations) { }
}
