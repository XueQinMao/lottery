package com.my.project.application.review;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.my.project.application.learning.DrawDeadline;
import com.my.project.application.review.DrawReview.Draw;
import com.my.project.application.review.DrawReview.Recommendation;
import com.my.project.infrastructure.persistence.entity.NumberRecord;
import com.my.project.infrastructure.persistence.entity.NumberRecordKind;
import com.my.project.infrastructure.persistence.mapper.LlmCallLogMapper.ReviewCall;
import com.my.project.infrastructure.persistence.repository.NumberRecordRepository;
import com.my.project.infrastructure.persistence.repository.LlmCallLogRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
class RecommendationReviewSessions {
    private static final Duration LEGACY_REPORT_DELAY = Duration.ofMinutes(2);

    private final LlmCallLogRepository logs;
    private final NumberRecordRepository tickets;

    List<Recommendation> includeLinkedSessions(Draw draw, List<Recommendation> reports) {
        var deadline = DrawDeadline.at(draw.openDate());
        var calls = logs.findReviewCalls(draw.openDate(), draw.openDate()).stream()
            .filter(call -> call.finishedAt().isBefore(deadline)).toList();
        if (calls.isEmpty()) {
            return reports;
        }

        var ids = calls.stream().map(ReviewCall::id).toList();
        var groupedTickets = tickets.list(Wrappers.lambdaQuery(NumberRecord.class)
                .eq(NumberRecord::getRecordKind, NumberRecordKind.RECOMMENDATION)
                .eq(NumberRecord::getOpenDate, draw.openDate())
                .in(NumberRecord::getLlmCallLogId, ids)
                .isNotNull(NumberRecord::getLlmTicketIndex)
                .orderByAsc(NumberRecord::getLlmTicketIndex))
            .stream().collect(Collectors.groupingBy(NumberRecord::getLlmCallLogId));
        var linked = calls.stream()
            .flatMap(call -> RecommendationReview.evaluate(draw, call,
                groupedTickets.getOrDefault(call.id(), List.of())).stream())
            .toList();
        return merge(reports, linked);
    }

    private static List<Recommendation> merge(List<Recommendation> reports, List<Recommendation> linked) {
        var byId = linked.stream().collect(Collectors.toMap(Recommendation::llmCallLogId, Function.identity()));
        var assigned = new HashSet<String>();
        var result = new ArrayList<Recommendation>();
        var explicitIds = reports.stream().map(Recommendation::llmCallLogId)
            .filter(Objects::nonNull).collect(Collectors.toSet());
        var legacyReports = reports.stream().filter(report -> report.llmCallLogId() == null).toList();
        var unmatchedSessions = linked.stream().filter(session -> !explicitIds.contains(session.llmCallLogId())).toList();
        for (var report : reports) {
            var session = report.llmCallLogId() == null
                ? matchLegacy(report, legacyReports, unmatchedSessions) : byId.get(report.llmCallLogId());
            if (session != null) {
                if (assigned.add(session.llmCallLogId())) {
                    result.add(report.withLlmCall(session.llmCallLogId(), session.llmModel()));
                }
            } else {
                result.add(report);
            }
        }
        linked.stream().filter(session -> !assigned.contains(session.llmCallLogId())).forEach(result::add);
        return result.stream().sorted(Comparator.comparing(Recommendation::generatedAt,
            Comparator.nullsLast(Comparator.reverseOrder()))).toList();
    }

    private static Recommendation matchLegacy(Recommendation report, List<Recommendation> reports,
            List<Recommendation> sessions) {
        var matches = sessions.stream().filter(session -> matchingTickets(report, session)).toList();
        if (matches.size() != 1) {
            return null;
        }
        var match = matches.getFirst();
        return reports.stream().filter(candidate -> matchingTickets(candidate, match)).count() == 1 ? match : null;
    }

    private static boolean matchingTickets(Recommendation report, Recommendation session) {
        var generated = report.generatedAt();
        var finished = session.generatedAt();
        if (generated == null || generated.isBefore(finished)
            || generated.isAfter(finished.plus(LEGACY_REPORT_DELAY))
            || report.tickets().size() != session.tickets().size()) {
            return false;
        }
        for (int index = 0; index < report.tickets().size(); index++) {
            var fileTicket = report.tickets().get(index);
            var savedTicket = session.tickets().get(index);
            if (fileTicket.kind() != savedTicket.kind()
                || !fileTicket.result().reds().equals(savedTicket.result().reds())
                || !fileTicket.result().blues().equals(savedTicket.result().blues())) {
                return false;
            }
        }
        return true;
    }
}
