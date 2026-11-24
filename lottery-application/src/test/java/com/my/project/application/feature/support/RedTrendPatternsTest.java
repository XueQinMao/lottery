package com.my.project.application.feature.support;

import com.my.project.application.feature.support.RedTrendPatterns.Point;
import com.my.project.application.feature.support.RedTrendPatterns.Segment;
import com.my.project.llm.service.NumberTrendModelService.Draw;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RedTrendPatternsTest {
    @Test
    void drawsSymmetricTrianglesInBothDirectionsAcrossOneOrTwoDraws() {
        for (int gap : List.of(1, 2)) {
            for (boolean inverted : List.of(false, true)) {
                var draws = new ArrayList<>(Collections.<List<Integer>>nCopies(gap + 2, List.of()));
                draws.set(0, inverted ? List.of(7, 9) : List.of(8));
                draws.set(gap, inverted ? List.of(8) : List.of(7, 9));
                var history = calculate(draws).history();
                int base = inverted ? 0 : gap;
                assertTrue(history.contains(segment(base, 7, base, 9)), "triangle base");
                assertTrue(history.contains(segment(0, inverted ? 7 : 8, gap, inverted ? 8 : 7)), "left side");
                assertTrue(history.contains(segment(0, inverted ? 9 : 8, gap, inverted ? 8 : 9)), "right side");
            }
        }
    }

    @Test
    void connectsAngledRunsInBothDirections() {
        for (int neighbor : List.of(18, 22)) {
            for (boolean reversed : List.of(false, true)) {
                var draws = reversed ? List.of(List.of(19, 21), List.of(neighbor), List.<Integer>of())
                    : List.of(List.of(neighbor), List.of(19, 21), List.<Integer>of());
                var history = calculate(draws).history();
                int base = reversed ? 0 : 1;
                int endpoint = neighbor == 18 ? 19 : 21;
                assertTrue(history.contains(segment(base, 19, base, 21)), "horizontal run");
                assertTrue(history.contains(segment(0, reversed ? endpoint : neighbor, 1,
                    reversed ? neighbor : endpoint)), "diagonal");
            }
        }
    }

    @Test
    void leavesIsolatedPairsAndDistantOrAsymmetricPointsUnconnected() {
        for (var draws : List.of(
            List.of(List.of(7, 9), List.<Integer>of(), List.of(10), List.<Integer>of()),
            List.of(List.of(7, 9), List.<Integer>of(), List.<Integer>of(), List.of(8), List.<Integer>of()))) {
            assertFalse(calculate(draws).history().contains(segment(0, 7, 0, 9)));
        }
        assertTrue(calculate(List.of()).history().isEmpty());
        assertTrue(calculate(List.of(List.of(7, 9))).history().isEmpty());
    }

    @Test
    void keepsTheExistingCandidateContinuationRules() {
        assertEquals(List.of(), RedTrendPatterns.candidateNumbers(List.of(List.of(7, 9), List.of(), List.of(8))));
        assertEquals(List.of(20), RedTrendPatterns.candidateNumbers(List.of(List.of(18), List.of(19, 21))));
    }

    private static RedTrendPatterns.Lines calculate(List<List<Integer>> draws) {
        var history = new ArrayList<Draw>();
        for (int index = 0; index < draws.size(); index++) {
            history.add(new Draw(Integer.toString(2026137 + index), draws.get(index), 1, List.of(), List.of()));
        }
        return RedTrendPatterns.calculate(history);
    }

    private static Segment segment(int fromRow, int fromNumber, int toRow, int toNumber) {
        return new Segment(new Point(fromRow, fromNumber), new Point(toRow, toNumber));
    }
}
