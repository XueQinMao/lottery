package com.my.project.application.agent.adapter;

import com.my.project.application.history.HistoryRecordService;
import com.my.project.application.review.DrawReview;
import com.my.project.application.review.DrawReviewService;
import com.my.project.llm.agent.dto.ReviewEvidence;
import com.my.project.llm.agent.port.ReviewEvidenceSource;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.stream.IntStream;

@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "lottery.agent", name = "enabled", havingValue = "true")
public class ReviewEvidenceAdapter implements ReviewEvidenceSource {
    private static final int MAX_RECOMMENDATIONS = 20;
    private final HistoryRecordService history;
    private final DrawReviewService reviews;

    @Override
    @Transactional(readOnly = true, timeout = 10)
    public ReviewEvidence load(String period) {
        String pinned = period;
        if (pinned == null) {
            var latest = history.getLatestRecords(1);
            if (latest.isEmpty()) {
                throw new NoSuchElementException("暂无开奖记录可供复盘");
            }
            pinned = latest.getFirst().getPeriod();
        }
        var review = reviews.find(pinned).orElseThrow(() -> new NoSuchElementException("该期尚无开奖记录"));
        var draw = review.draw();
        var previous = history.findRecordsEndingAt(draw.period(), 2);
        Integer previousBlue = previous.size() >= 2 ? previous.get(1).getSpecial() : null;
        var features = review.features().stream().map(feature -> new ReviewEvidence.Feature(feature.code(),
            feature.label(), feature.actual(), feature.candidates(), feature.status().name(),
            feature.sourcePeriod(), feature.generatedAt())).toList();
        var recommendations = IntStream.range(0, Math.min(MAX_RECOMMENDATIONS, review.recommendations().size()))
            .mapToObj(index -> recommendation(review.recommendations().get(index), index, draw.blue())).toList();
        return new ReviewEvidence(draw.period(), draw.blue(), previousBlue, draw.reds(), features, recommendations,
            review.recommendations().size() > MAX_RECOMMENDATIONS);
    }

    private static ReviewEvidence.Recommendation recommendation(DrawReview.Recommendation row, int index, int blue) {
        var singles = blues(row, false);
        var compounds = blues(row, true);
        return new ReviewEvidence.Recommendation("recommendation-" + (index + 1), row.generatedAt(), singles, compounds,
            singles.contains(blue), compounds.contains(blue));
    }

    private static List<Integer> blues(DrawReview.Recommendation row, boolean compound) {
        return row.tickets().stream().filter(ticket -> (ticket.kind() == DrawReview.TicketKind.COMPLEX) == compound)
            .flatMap(ticket -> ticket.result().blues().stream()).distinct().sorted().toList();
    }
}
