package com.my.project.llm;

import com.my.project.llm.bo.FeatureTrendKind;
import com.my.project.llm.bo.FeatureTrendInput;
import com.my.project.llm.support.FeatureTrendInferenceParser;
import com.alibaba.fastjson2.JSON;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class FeatureTrendInferenceParserTest {
    private static final List<String> PERIODS = List.of("2026132");
    private static final String OUTPUT = """
        {"observation":"末段走势","candidates":[{"value":"%s","reason":"观察末段",
        "caution":"也有转路可能","evidencePeriods":["2026132"]}],"counterEvidence":"样本内有转路"}
        """;

    @Test
    void historicalInputsWithoutContextRemainReadable() throws Exception {
        String historical = """
            {"endPeriod":"2026132","periods":["2026132"],"groups":[],"referenceBlue":12}
            """;
        for (var input : List.of(JSON.parseObject(historical, FeatureTrendInput.class),
                new ObjectMapper().readValue(historical, FeatureTrendInput.class))) {
            assertNull(input.context());
            assertEquals(12, input.referenceBlue());
            assertEquals(PERIODS, input.periods());
        }
    }

    @Test
    void relatedHistoricalValuesDoNotBecomeBlockingConstraintsOnThePrediction() {
        var relatedParity = new FeatureTrendInput.Group("oddEven", "奇偶个数", "历史实际数量", false, 0, 6,
            List.of(new FeatureTrendInput.Series("odd", "奇数", List.of(3))));
        var input = new FeatureTrendInput("2026132", PERIODS, List.of(relatedParity), null,
            new FeatureTrendInput.Context(2, List.of("sum"), List.of(), "2026132", null, List.of(), List.of()));
        var inference = FeatureTrendInferenceParser.parse(OUTPUT.formatted("124"), FeatureTrendKind.RED_SUM, input);
        assertEquals("124", inference.candidates().getFirst().value());
    }

    @Test
    void blueDeltaCanonicalizesSignsAndRejectsImpossibleNextNumbers() {
        var input = new FeatureTrendInput(PERIODS.getFirst(), PERIODS, List.of(), 12);
        var kind = FeatureTrendKind.BLUE_DELTA;
        for (String value : List.of("+3", "−4", "0")) {
            var result = FeatureTrendInferenceParser.parse(OUTPUT.formatted(value), kind, input);
            assertEquals(value.replace("+", "").replace("−", "-"), result.candidates().getFirst().value());
        }
        for (String invalid : List.of("+5", "-12", "16", "-3~-5")) {
            assertThrows(IllegalArgumentException.class,
                () -> FeatureTrendInferenceParser.parse(OUTPUT.formatted(invalid), kind, input));
        }
    }

    @Test
    void tailRoadCanonicalizesSingleNumbersButRejectsCompoundValues() {
        for (String alias : List.of("2", "２路", "2　路")) {
            var inference = FeatureTrendInferenceParser.parse(OUTPUT.formatted(alias), FeatureTrendKind.RED_TAIL, PERIODS);
            assertEquals("2路", inference.candidates().getFirst().value());
        }
        for (String invalid : List.of("3路", "0路或1路", "0:1:0", "可能2路")) {
            var failure = assertThrows(IllegalArgumentException.class,
                () -> FeatureTrendInferenceParser.parse(OUTPUT.formatted(invalid), FeatureTrendKind.RED_TAIL, PERIODS));
            assertTrue(failure.getMessage().contains("第1个候选"));
            assertTrue(failure.getMessage().contains("0路、1路或2路"));
        }
    }
}
