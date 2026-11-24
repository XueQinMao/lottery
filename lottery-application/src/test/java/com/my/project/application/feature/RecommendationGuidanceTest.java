package com.my.project.application.feature;

import com.alibaba.fastjson2.JSON;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.my.project.application.feature.support.RecommendationGuidanceService;
import com.my.project.application.learning.DrawDeadline;
import com.my.project.infrastructure.persistence.entity.NumberRecord;
import com.my.project.infrastructure.persistence.entity.HistoryRecord;
import com.my.project.infrastructure.persistence.entity.LlmCallLog;
import com.my.project.infrastructure.persistence.mapper.LlmCallLogMapper.ReviewCall;
import com.my.project.infrastructure.persistence.repository.NumberRecordRepository;
import com.my.project.infrastructure.persistence.repository.LlmCallLogRepository;
import com.my.project.llm.bo.HybridRecommendationInput;
import com.my.project.llm.bo.HybridRecommendationInput.Forecast;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;

class RecommendationGuidanceTest {
    private final LlmCallLogRepository calls = mock(LlmCallLogRepository.class);
    private final NumberRecordRepository tickets = mock(NumberRecordRepository.class);
    private final RecommendationGuidanceService service = new RecommendationGuidanceService(calls, tickets);

    @Test
    void detectsTheKnownSumAndRoadConflictWithoutASingleSettledSample() {
        var result = service.forRequest(input(
            new Forecast("redSum", "", "", List.of("115", "103", "73")),
            new Forecast("redRoad", "", "", List.of("1:2:3", "3:1:2", "2:2:2"))), List.of());

        assertFalse(result.fullMatchFeasible());
        assertTrue(result.currentConflicts().getFirst().contains("和值"));
        assertTrue(result.currentConflicts().getFirst().contains("012"));
        assertNull(result.reviewNote());
    }

    @Test
    void findsAFullMatchOnlyWhenBothColorsHaveAFeasibleCombination() {
        var sum = new Forecast("redSum", "", "", List.of("21"));
        var shortSpan = new Forecast("redSpan", "", "", List.of("5"));
        var longSpan = new Forecast("redSpan", "", "", List.of("6"));
        assertTrue(service.forRequest(input(sum, shortSpan), List.of()).fullMatchFeasible());
        assertFalse(service.forRequest(input(sum, longSpan), List.of()).fullMatchFeasible());
        assertFalse(service.forRequest(input(sum, shortSpan, new Forecast("blueSize", "", "", List.of("小")),
            new Forecast("blueInterval", "", "", List.of("13-16"))), List.of()).fullMatchFeasible());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void feedsBackFeatureMissesFromTheLinkedPreDrawRequest(boolean nativeDashScope) {
        var date = LocalDate.of(2026, 11, 24);
        var deadline = DrawDeadline.at(date);
        var draw = HistoryRecord.builder().period("2026135").openDate(date).build();
        when(calls.findReviewCalls(date, date)).thenReturn(List.of(
            new ReviewCall(date, 10L, deadline),
            new ReviewCall(date, 20L, deadline.minusSeconds(60))));
        var saved = new LlmCallLog();
        String priorInput = """
            {"targetPeriod":"2026135","forecasts":[{"code":"redZones","values":["2:2:2"]}]}
            """;
        var messages = Map.of("messages", List.of(Map.of("role", "user", "content", priorInput)));
        saved.setRequestBody(JSON.toJSONString(nativeDashScope ? Map.of("input", messages) : messages));
        when(calls.findById(20L)).thenReturn(Optional.of(saved));
        when(tickets.list(argThat((Wrapper<NumberRecord> query) -> query != null))).thenReturn(List.of(
            NumberRecord.builder().llmTicketIndex(4).redBalls("4,7,15,17,20,30").blueBalls("12").build(),
            NumberRecord.builder().llmTicketIndex(5).redBalls("1,4,15,19,20,30").blueBalls("14").build()));

        var result = service.forRequest(input(new Forecast("redSum", "", "", List.of("21"))), List.of(draw));

        assertTrue(result.fullMatchFeasible());
        assertTrue(result.reviewNote().contains("2026135"));
        assertTrue(result.reviewNote().contains("三区比"));
        verify(calls, never()).findById(10L);
    }

    private static HybridRecommendationInput input(Forecast... forecasts) {
        return new HybridRecommendationInput("2026136", List.of(forecasts), null, null, Map.of(), null);
    }
}
