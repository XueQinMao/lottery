package com.my.project.application.agent;

import com.my.project.application.agent.adapter.ReviewEvidenceAdapter;
import com.my.project.application.history.HistoryRecordService;
import com.my.project.application.review.DrawReview;
import com.my.project.application.review.DrawReviewService;
import com.my.project.infrastructure.persistence.entity.HistoryRecord;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class ReviewEvidenceAdapterTest {
    @Test
    void pinsLatestPeriodAndSeparatesSingleAndCompoundCoverage() {
        var history = mock(HistoryRecordService.class);
        var reviews = mock(DrawReviewService.class);
        var current = HistoryRecord.builder().period("2026137").special(12).build();
        var previous = HistoryRecord.builder().period("2026136").special(5).build();
        when(history.getLatestRecords(1)).thenReturn(List.of(current));
        when(history.findRecordsEndingAt("2026137", 2)).thenReturn(List.of(current, previous));
        var draw = new DrawReview.Draw("2026137", LocalDate.of(2026, 11, 29), List.of(1, 2, 3, 4, 5, 6), 12);
        var single = new DrawReview.Ticket(DrawReview.TicketKind.RECOMMENDED, "推荐", result(List.of(8)), null);
        var compound = new DrawReview.Ticket(DrawReview.TicketKind.COMPLEX, "复式", result(List.of(12, 15)), null);
        var recommendation = new DrawReview.Recommendation("report.json", null, "2026136", List.of(single, compound),
            3, 0, 0, null, null, null);
        when(reviews.find("2026137")).thenReturn(Optional.of(new DrawReview(draw,
            new DrawReview.FeatureSummary(0, 0, 0, 0, 0), List.of(), List.of(recommendation))));

        var snapshot = new ReviewEvidenceAdapter(history, reviews).load(null);
        assertThat(snapshot.period()).isEqualTo("2026137");
        assertThat(snapshot.previousBlue()).isEqualTo(5);
        assertThat(snapshot.recommendations()).singleElement().satisfies(row -> {
            assertThat(row.singleCovered()).isFalse();
            assertThat(row.compoundCovered()).isTrue();
            assertThat(row.singleBlues()).containsExactly(8);
        });
        verify(reviews).find("2026137");
        verifyNoMoreInteractions(reviews);
    }

    private static DrawReview.TicketResult result(List<Integer> blues) {
        return new DrawReview.TicketResult(List.of(1, 2, 3, 4, 5, 6), blues, List.of(), false, 1, 0, 0, List.of());
    }
}
