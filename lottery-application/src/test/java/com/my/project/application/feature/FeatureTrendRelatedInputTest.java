package com.my.project.application.feature;

import com.alibaba.fastjson2.JSON;
import com.my.project.application.feature.dto.FeatureTrendForecast.Plan;
import com.my.project.application.feature.support.FeatureTrendPreparation;
import com.my.project.application.feature.support.ForecastTargetPeriod;
import com.my.project.application.history.HistoryRecordService;
import com.my.project.application.history.support.FeatureStatsCalculator;
import com.my.project.infrastructure.persistence.entity.HistoryRecord;
import com.my.project.llm.bo.FeatureTrendInput;
import org.junit.jupiter.api.Test;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class FeatureTrendRelatedInputTest {
    private static final String SOURCE = "2026138";

    @Test
    void preparesRelatedHistoryForEveryTargetWithoutDuplicatesOrMisalignedSeries() {
        var plan = prepare();
        var related = Map.ofEntries(
            Map.entry("redZones", List.of("coldHot", "zone1ColdHot", "zone2ColdHot", "zone3ColdHot", "size", "sum", "span", "extrema")),
            Map.entry("redTemperature", List.of("zones", "threeZone")),
            Map.entry("redParity", List.of("sum", "sumProperties", "tailCounts", "primeRatio")),
            Map.entry("redRoad", List.of("sum", "sumProperties", "headRoad", "tailRoad", "extrema")),
            Map.entry("redSum", List.of("oddEven", "road", "tailCounts", "size", "zones", "span", "extrema")),
            Map.entry("redSpan", List.of("extrema", "extremaDelta", "zones", "size", "sum")),
            Map.entry("redSize", List.of("zones", "zone2Size", "sum", "span", "extrema")),
            Map.entry("redPrime", List.of("oddEven", "zones", "size", "coldHot")),
            Map.entry("redHead", List.of("extrema", "span", "zones", "road", "size")),
            Map.entry("redTail", List.of("extrema", "span", "zones", "road", "size")),
            Map.entry("redEndings", List.of("sum", "sumProperties", "oddEven", "zones", "size", "extrema")));
        assertEquals(17, plan.items().size());
        for (var item : plan.items()) {
            var input = item.input();
            var codes = input.groups().stream().map(FeatureTrendInput.Group::code).toList();
            var expected = item.blue() ? List.of("coldHot", "oddEven", "road", "size", "intervals", "blueDelta")
                : related.get(item.code());
            assertTrue(codes.containsAll(expected), item.code() + " missing related groups: " + codes);
            assertEquals(codes.size(), codes.stream().distinct().count(), item.code());
            input.groups().forEach(group -> group.series().forEach(series -> assertEquals(30, series.values().size())));
            assertEquals(SOURCE, input.periods().getLast());
            if (!item.code().equals("blueDelta")) {
                assertNull(input.referenceBlue());
            }
        }
    }

    @Test
    void includesRawDrawsAndCurrentNumberAttributesAndPreservesTheContextInJson() {
        for (var item : prepare().items()) {
            var serialized = JSON.toJSONString(item.input());
            var context = JSON.parseObject(serialized).getJSONObject("context");
            assertNotNull(context, item.code());
            assertEquals(2, context.getIntValue("version"));
            assertEquals(30, context.getJSONArray("draws").size());
            assertEquals(SOURCE, context.getString("temperatureBasisPeriod"));
            var attributes = context.getJSONArray("numbers");
            assertEquals(item.blue() ? 16 : 33, attributes.size());
            assertEquals(item.input(), JSON.parseObject(serialized, FeatureTrendInput.class));
            if (!item.blue()) {
                assertEquals("合", attributes.getJSONObject(0).getString("primeType"));
                assertEquals("质", attributes.getJSONObject(1).getString("primeType"));
            }
        }
    }

    private static Plan prepare() {
        var history = mock(HistoryRecordService.class);
        var target = mock(ForecastTargetPeriod.class);
        var rows = IntStream.rangeClosed(79, 138).boxed().sorted(Comparator.reverseOrder())
            .map(period -> HistoryRecord.builder().period(String.format("2026%03d", period))
                .num1(1).num2(6).num3(12).num4(16).num5(25).num6(33).special(8).build()).toList();
        when(history.getRecordsEndingAt(SOURCE, 60)).thenReturn(rows);
        when(history.analyzeFeatureStats(30, SOURCE)).thenReturn(FeatureStatsCalculator.calculate(rows.subList(0, 30)));
        when(target.after(any())).thenReturn("2026139");
        return new FeatureTrendPreparation(history, target).prepare(SOURCE);
    }
}
