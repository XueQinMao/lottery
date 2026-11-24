package com.my.project.application.review;

import com.my.project.application.history.support.FeatureStatsCalculator;
import com.my.project.llm.bo.FeatureTrendKind;
import com.my.project.llm.bo.HybridRecommendationInput.Forecast;
import com.my.project.llm.bo.HybridRecommendationInput.TemperaturePool;

import java.util.List;

final class RedFeatureMatcher {
    private static final long INVALID_CANDIDATE = -1;
    private final FeatureTrendKind[] kinds;
    private final long[][] candidates;
    private final long[][] contributions;

    RedFeatureMatcher(List<Forecast> forecasts, TemperaturePool temperature) {
        kinds = new FeatureTrendKind[forecasts.size()];
        candidates = new long[forecasts.size()][];
        contributions = new long[forecasts.size()][34];
        for (int index = 0; index < forecasts.size(); index++) {
            var forecast = forecasts.get(index);
            var kind = FeatureTrendKind.fromCode(forecast.code());
            kinds[index] = kind;
            candidates[index] = forecast.values().stream().mapToLong(value -> encode(kind, value)).toArray();
            for (int number = 1; number <= 33; number++) {
                contributions[index][number] = contribution(kind, number, temperature);
            }
        }
    }

    long match(int[] reds) {
        int mainMask = 0;
        int candidateMask = 0;
        for (int index = 0; index < kinds.length; index++) {
            long actual = actual(index, reds);
            var values = candidates[index];
            for (int rank = 0; rank < values.length; rank++) {
                if (actual == values[rank]) {
                    candidateMask |= 1 << index;
                    if (rank == 0) {
                        mainMask |= 1 << index;
                    }
                    break;
                }
            }
        }
        // 合并两个掩码，避免在百万次组合核对中为每次结果分配对象。
        return ((long) mainMask << 32) | candidateMask;
    }

    private long actual(int index, int[] reds) {
        return switch (kinds[index]) {
            case RED_HEAD -> reds[0] % 3;
            case RED_TAIL -> reds[5] % 3;
            case RED_SPAN -> reds[5] - reds[0];
            default -> {
                var values = contributions[index];
                yield values[reds[0]] + values[reds[1]] + values[reds[2]]
                    + values[reds[3]] + values[reds[4]] + values[reds[5]];
            }
        };
    }

    private static long contribution(FeatureTrendKind kind, int number, TemperaturePool temperature) {
        return switch (kind) {
            case RED_SUM -> number;
            case RED_ZONES -> counter((number - 1) / 11);
            case RED_ROAD -> counter(number % 3);
            case RED_PARITY -> counter(number % 2 == 1 ? 0 : 1);
            case RED_SIZE -> counter(number <= 16 ? 0 : 1);
            case RED_PRIME -> counter(FeatureStatsCalculator.primeCount(List.of(number)) == 1 ? 0 : 1);
            case RED_ENDINGS -> counter(number % 10);
            case RED_TEMPERATURE -> {
                int band = temperature.cold().contains(number) ? 0 : temperature.warm().contains(number) ? 1 : 2;
                yield counter(band) + counter(((number - 1) / 11 + 1) * 3 + band);
            }
            case RED_HEAD, RED_TAIL, RED_SPAN -> 0;
            default -> throw new IllegalArgumentException("红球特征匹配器不支持 " + kind.code());
        };
    }

    private static long counter(int position) {
        // 每格最多计数六个红球，四位足够存放，计数相加不会向相邻格进位。
        return 1L << (position * 4);
    }

    private static long encode(FeatureTrendKind kind, String value) {
        if (value == null) {
            return INVALID_CANDIDATE;
        }
        if (kind == FeatureTrendKind.RED_HEAD || kind == FeatureTrendKind.RED_TAIL) {
            return value.matches("[0-2]路") ? value.charAt(0) - '0' : INVALID_CANDIDATE;
        }
        if (kind == FeatureTrendKind.RED_SUM || kind == FeatureTrendKind.RED_SPAN) {
            try {
                int number = Integer.parseInt(value);
                return Integer.toString(number).equals(value) && number >= 0 ? number : INVALID_CANDIDATE;
            } catch (NumberFormatException invalid) {
                return INVALID_CANDIDATE;
            }
        }
        int fields = switch (kind) {
            case RED_ZONES, RED_ROAD -> 3;
            case RED_PARITY, RED_SIZE, RED_PRIME -> 2;
            case RED_ENDINGS -> 10;
            case RED_TEMPERATURE -> 12;
            default -> throw new IllegalArgumentException("红球特征编码不支持 " + kind.code());
        };
        String pattern = kind == FeatureTrendKind.RED_TEMPERATURE
            ? "[0-6]:[0-6]:[0-6](\\|[0-6]:[0-6]:[0-6]){3}"
            : "[0-6](:[0-6]){" + (fields - 1) + "}";
        if (!value.matches(pattern)) {
            return INVALID_CANDIDATE;
        }
        var parts = value.split("[:|]");
        long encoded = 0;
        for (int index = 0; index < parts.length; index++) {
            encoded += (long) (parts[index].charAt(0) - '0') << (index * 4);
        }
        return encoded;
    }
}
