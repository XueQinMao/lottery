package com.my.project.application.review;

import com.alibaba.fastjson2.JSON;
import com.my.project.application.feature.support.RecommendationFeatureHits;
import com.my.project.llm.bo.FeatureTrendKind;
import com.my.project.llm.bo.HybridRecommendationInput;
import com.my.project.llm.bo.HybridRecommendationInput.Forecast;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Arrays;
import java.util.Random;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

class RedFeatureMatcherTest {
    @Test
    void recognizesAnExactMatchAcrossEveryRedFeatureIncludingZoneTemperatures() {
        int[] reds = {1, 6, 7, 10, 12, 18};
        var numbers = IntStream.of(reds).boxed().toList();
        var pool = new HybridRecommendationInput.TemperaturePool(List.of(1, 6), List.of(7, 10), List.of(12, 18));
        var forecasts = Arrays.stream(FeatureTrendKind.values()).filter(kind -> !kind.blue())
            .map(kind -> new Forecast(kind.code(), kind.label(), "", List.of(
                RecommendationFeatureHits.actual(kind, numbers, 0, pool, null)))).toList();
        long actual = new RedFeatureMatcher(forecasts, pool).match(reds);
        int allFeatures = (1 << forecasts.size()) - 1;

        assertThat((int) (actual >>> 32)).isEqualTo(allFeatures);
        assertThat((int) actual).isEqualTo(allFeatures);
    }

    @Test
    void matchesAllRedFeaturesUsingTheSameDefinitionsAsRecommendationScoring() throws IOException {
        try (var resource = getClass().getResourceAsStream("/review/feature-conflicts-2026140.json")) {
            assertThat(resource).isNotNull();
            var input = JSON.parseObject(new String(resource.readAllBytes(), StandardCharsets.UTF_8), HybridRecommendationInput.class);
            var forecasts = input.forecasts().stream().filter(item -> !FeatureTrendKind.fromCode(item.code()).blue()).toList();
            assertThat(forecasts).hasSize(11);
            var matcher = new RedFeatureMatcher(forecasts, input.redTemperature());
            var random = new Random(2026140);
            for (int sample = 0; sample < 1_000; sample++) {
                int[] reds = random.ints(1, 34).distinct().limit(6).sorted().toArray();
                var numbers = IntStream.of(reds).boxed().toList();
                int main = 0;
                int candidates = 0;
                for (int index = 0; index < forecasts.size(); index++) {
                    var forecast = forecasts.get(index);
                    var actual = RecommendationFeatureHits.actual(FeatureTrendKind.fromCode(forecast.code()),
                        numbers, 0, input.redTemperature(), null);
                    int rank = forecast.values().indexOf(actual);
                    if (rank == 0) {
                        main |= 1 << index;
                    }
                    if (rank >= 0) {
                        candidates |= 1 << index;
                    }
                }
                long actual = matcher.match(reds);
                assertThat((int) (actual >>> 32)).as("主推匹配 %s", numbers).isEqualTo(main);
                assertThat((int) actual).as("候选匹配 %s", numbers).isEqualTo(candidates);
            }
        }
    }

    @Test
    void preservesExactStringMatchingForNonCanonicalHistoricalCandidates() {
        var matcher = new RedFeatureMatcher(List.of(
            new Forecast("redSum", "", "", List.of("0103", "103")),
            new Forecast("redParity", "", "", List.of("03:3", "3:3")),
            new Forecast("redEndings", "", "", List.of("6:6:6:6:6:6:6:6:6:6"))), null);
        int[] reds = {1, 10, 13, 20, 27, 32};
        long actual = matcher.match(reds);

        assertThat((int) (actual >>> 32)).isZero();
        assertThat((int) actual).isEqualTo(3);
    }
}
