package com.my.project.application.feature.support;

import com.my.project.application.history.support.FeatureStatsCalculator;
import com.my.project.application.history.vo.DrawTrendVo;
import com.my.project.llm.bo.ColdHotAnalysisBo;
import com.my.project.llm.bo.FeatureTrendInput.Context;
import com.my.project.llm.bo.FeatureTrendInput.Draw;
import com.my.project.llm.bo.FeatureTrendInput.NumberAttribute;
import com.my.project.llm.bo.FeatureTrendInput.PoolDistribution;
import com.my.project.llm.bo.FeatureTrendKind;

import java.util.List;
import java.util.Objects;
import java.util.stream.IntStream;
import java.util.stream.Stream;

final class FeatureTrendContexts {
    private static final int VERSION = 2;

    private FeatureTrendContexts() { }

    static Context create(DrawTrendVo trends, ColdHotAnalysisBo temperature, FeatureTrendKind kind) {
        var numbers = IntStream.rangeClosed(1, kind.blue() ? 16 : 33)
            .mapToObj(number -> attribute(number, kind.blue(), temperature)).toList();
        var draws = trends.draws().stream().map(draw -> new Draw(draw.period(), draw.reds(), draw.blue())).toList();
        return new Context(VERSION, kind.groups(), draws, trends.periods().getLast(),
            kind.blue() ? trends.draws().getLast().blue() : null, numbers, pools(numbers, kind.blue()));
    }

    private static NumberAttribute attribute(int number, boolean blue, ColdHotAnalysisBo temperature) {
        int intervalStart = (number - 1) / 4 * 4 + 1;
        String primeType = null;
        if (!blue) {
            primeType = FeatureStatsCalculator.primeCount(List.of(number)) == 1 ? "质" : "合";
        }
        return new NumberAttribute(number, blue ? null : (number - 1) / 11 + 1,
            blue ? intervalStart + "-" + (intervalStart + 3) : null, number % 2 == 0 ? "偶" : "奇",
            number % 3 + "路", number <= (blue ? 8 : 16) ? "小" : "大",
            primeType, blue ? null : number % 10, band(number, blue, temperature));
    }

    private static String band(int number, boolean blue, ColdHotAnalysisBo temperature) {
        var cold = blue ? temperature.getBlueColdBalls() : temperature.getRedColdBalls();
        var warm = blue ? temperature.getBlueWarmBalls() : temperature.getRedWarmBalls();
        return cold.contains(number) ? "冷" : warm.contains(number) ? "温" : "热";
    }

    private static List<PoolDistribution> pools(List<NumberAttribute> numbers, boolean blue) {
        var zones = blue ? Stream.<Integer>of((Integer) null)
            : Stream.concat(Stream.<Integer>of((Integer) null), IntStream.rangeClosed(1, 3).boxed());
        return zones.flatMap(zone -> List.of("冷", "温", "热").stream().map(temperature -> {
            var selected = numbers.stream().filter(number -> zone == null || Objects.equals(zone, number.zone()))
                .filter(number -> temperature.equals(number.temperature())).toList();
            return new PoolDistribution(zone, temperature, selected.size(),
                selected.stream().filter(number -> "质".equals(number.primeType())).count(),
                selected.stream().filter(number -> "奇".equals(number.parity())).count(),
                selected.stream().filter(number -> "小".equals(number.size())).count());
        })).toList();
    }
}
