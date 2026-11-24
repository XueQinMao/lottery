package com.my.project.llm.bo;

import java.util.List;

/** The same chronological snapshot is used to render charts and check model evidence. */
public record FeatureTrendInput(String endPeriod, List<String> periods, List<Group> groups, Integer referenceBlue,
                                Context context) {
    public FeatureTrendInput(String endPeriod, List<String> periods, List<Group> groups) {
        this(endPeriod, periods, groups, null, null);
    }

    public FeatureTrendInput(String endPeriod, List<String> periods, List<Group> groups, Integer referenceBlue) {
        this(endPeriod, periods, groups, referenceBlue, null);
    }

    public record Context(int version, List<String> targetGroupCodes, List<Draw> draws,
                          String temperatureBasisPeriod, Integer latestBlue,
                          List<NumberAttribute> numbers, List<PoolDistribution> pools) {
        public Context {
            targetGroupCodes = List.copyOf(targetGroupCodes);
            draws = List.copyOf(draws);
            numbers = List.copyOf(numbers);
            pools = List.copyOf(pools);
        }
    }

    public record Draw(String period, List<Integer> reds, Integer blue) {
        public Draw { reds = List.copyOf(reds); }
    }

    public record NumberAttribute(int number, Integer zone, String interval, String parity, String road,
                                  String size, String primeType, Integer ending, String temperature) { }

    public record PoolDistribution(Integer zone, String temperature, int count, long primes, long odds, long small) { }

    public record Group(String code, String label, String description, boolean occurrence,
                        int min, int max, List<Series> series) { }

    public record Series(String code, String label, List<Integer> values) { }
}
