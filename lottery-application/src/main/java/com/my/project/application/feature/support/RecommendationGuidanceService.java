package com.my.project.application.feature.support;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.my.project.application.learning.DrawDeadline;
import com.my.project.infrastructure.persistence.entity.NumberRecord;
import com.my.project.infrastructure.persistence.entity.NumberRecordKind;
import com.my.project.infrastructure.persistence.entity.HistoryRecord;
import com.my.project.infrastructure.persistence.repository.NumberRecordRepository;
import com.my.project.infrastructure.persistence.repository.LlmCallLogRepository;
import com.my.project.llm.bo.FeatureTrendKind;
import com.my.project.llm.bo.HybridRecommendationInput;
import com.my.project.llm.bo.HybridRecommendationInput.Guidance;
import com.my.project.llm.bo.LotteryAdjustViewBo.FeatureHit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class RecommendationGuidanceService {
    private static final int REVIEW_WINDOW = 30;
    private static final int FIRST_MATCH_INDEX =
        HybridRecommendationInput.SINGLE_COUNT - HybridRecommendationInput.FULL_MATCH_COUNT + 1;
    private static final ObjectMapper JSON = new ObjectMapper()
        .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    private final LlmCallLogRepository calls;
    private final NumberRecordRepository tickets;

    public Guidance forRequest(HybridRecommendationInput input, List<HistoryRecord> draws) {
        var conflicts = RecommendationConstraints.conflicts(input);
        return new Guidance(conflicts.isEmpty(), conflicts, latestReviewNote(draws, input.targetPeriod()).orElse(null));
    }

    private Optional<String> latestReviewNote(List<HistoryRecord> draws, String targetPeriod) {
        var recent = draws.stream().filter(draw -> draw.getPeriod().compareTo(targetPeriod) < 0)
            .limit(REVIEW_WINDOW).toList();
        if (recent.isEmpty()) {
            return Optional.empty();
        }
        var byDate = recent.stream().collect(Collectors.toMap(HistoryRecord::getOpenDate, Function.identity(),
            (first, ignored) -> first));
        for (var call : calls.findReviewCalls(recent.getLast().getOpenDate(), recent.getFirst().getOpenDate())) {
            var draw = byDate.get(call.openDate());
            if (draw == null || !call.finishedAt().isBefore(DrawDeadline.at(call.openDate()))) {
                continue;
            }
            var note = reviewNote(draw.getPeriod(), call.id());
            if (note.isPresent()) {
                return note.filter(text -> !text.isEmpty());
            }
        }
        return Optional.empty();
    }

    private Optional<String> reviewNote(String period, long callId) {
        var call = calls.findById(callId);
        if (call.isEmpty()) {
            return Optional.empty();
        }
        try {
            var input = parseInput(call.get().getRequestBody());
            if (input.isEmpty() || !period.equals(input.get().targetPeriod()) || input.get().forecasts() == null) {
                return Optional.empty();
            }
            var groups = tickets.list(Wrappers.lambdaQuery(NumberRecord.class)
                .eq(NumberRecord::getRecordKind, NumberRecordKind.RECOMMENDATION)
                .eq(NumberRecord::getLlmCallLogId, callId)
                .between(NumberRecord::getLlmTicketIndex, FIRST_MATCH_INDEX, HybridRecommendationInput.SINGLE_COUNT)
                .orderByAsc(NumberRecord::getLlmTicketIndex));
            if (groups.size() != HybridRecommendationInput.FULL_MATCH_COUNT) {
                return Optional.empty();
            }
            return Optional.of(summarize(period, input.get(), groups));
        } catch (JsonProcessingException | IllegalArgumentException invalid) {
            log.debug("历史推荐复盘输入不可用 callLogId={}", callId, invalid);
            return Optional.empty();
        }
    }

    private static Optional<HybridRecommendationInput> parseInput(String request) throws JsonProcessingException {
        var body = JSON.readTree(request);
        var messages = body.path("input").path("messages");
        if (messages.isMissingNode()) {
            messages = body.path("messages");
        }
        for (JsonNode message : messages) {
            if ("user".equals(message.path("role").asText()) && message.path("content").isTextual()) {
                return Optional.ofNullable(JSON.readValue(message.path("content").asText(), HybridRecommendationInput.class));
            }
        }
        return Optional.empty();
    }

    private static String summarize(String period, HybridRecommendationInput input, List<NumberRecord> groups) {
        var missesByGroup = groups.stream().map(ticket -> {
            var reds = Arrays.stream(ticket.getRedBalls().split(",")).map(String::strip).map(Integer::valueOf).toList();
            var hits = RecommendationFeatureHits.single(reds, Integer.parseInt(ticket.getBlueBalls().strip()), input);
            return hits.getHits().stream().filter(hit -> "MISS".equals(hit.getHitType())).toList();
        }).filter(misses -> !misses.isEmpty()).toList();
        if (missesByGroup.isEmpty()) {
            return "";
        }
        String examples = missesByGroup.stream().flatMap(List::stream).map(FeatureHit::getCode)
            .distinct().limit(3).map(FeatureTrendKind::fromCode)
            .map(kind -> (kind.blue() ? "蓝球" : "红球") + kind.label()).collect(Collectors.joining("、"));
        return "%s期有%d组特征匹配票未满足当时的全部候选，涉及%s。本期理由请以号码的实算结果为准。"
            .formatted(period, missesByGroup.size(), examples);
    }

}
