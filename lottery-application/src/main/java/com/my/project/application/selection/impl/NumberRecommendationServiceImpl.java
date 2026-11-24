package com.my.project.application.selection.impl;

import com.my.project.llm.bo.LotteryAdjustRespBo;
import com.my.project.infrastructure.persistence.entity.NumberRecord;
import com.my.project.infrastructure.persistence.entity.NumberRecordKind;
import com.my.project.application.learning.DrawDeadline;
import com.my.project.infrastructure.persistence.repository.NumberRecordRepository;
import com.my.project.application.enums.PrizeLevelEnum;
import com.my.project.application.history.HistoryRecordService;
import com.my.project.application.selection.NumberRecommendationService;
import com.my.project.application.selection.enums.BuyRecordType;
import com.my.project.application.selection.dto.BuyRecordDto;
import com.my.project.application.selection.vo.BuyRecordVo;
import lombok.AllArgsConstructor;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.math.NumberUtils;
import org.apache.commons.lang3.tuple.Pair;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * NumberRecommendationServiceImpl
 *
 * @author 刘强
 * @version 2025/12/29 20:03
 **/
@Service
@Primary
@AllArgsConstructor
public class NumberRecommendationServiceImpl implements NumberRecommendationService {

    private final NumberRecordRepository numberRecords;

    private final HistoryRecordService historyRecordService;

    @Override
    public void batchSave(LotteryAdjustRespBo adjustRespBo, LocalDate openDate, BuyRecordType type, Long llmCallLogId) {
        if (adjustRespBo == null) {
            return;
        }
        LocalDateTime now = LocalDateTime.now(DrawDeadline.ZONE);
        List<NumberRecord> buyRecords = new ArrayList<>();

        // 各组单式：购买号=调整后单式，不含组内复式
        CollectionUtils.emptyIfNull(adjustRespBo.getAdjustedTickets()).forEach(t ->
            buyRecords.add(NumberRecord.builder().recordKind(NumberRecordKind.RECOMMENDATION)
                .type(type.name())
                .openDate(openDate)
                .oriRedBalls(joinBalls(t.getOriginalRedBalls()))
                .oriBlueBall(toBallStr(t.getOriginalBlueBall()))
                .adjustedRedBalls(joinBalls(t.getAdjustedRedBalls()))
                .adjustedBlueBalls(toBallStr(t.getAdjustedBlueBall()))
                .redBalls(joinBalls(t.getAdjustedRedBalls()))
                .blueBalls(toBallStr(t.getAdjustedBlueBall()))
                .totalBets(1)
                .explanation(t.getReason())
                .llmCallLogId(llmCallLogId)
                .llmTicketIndex(llmCallLogId == null ? null : buyRecords.size() + 1)
                .createTime(now)
                .build()));

        LotteryAdjustRespBo.FinalRecommendation finalRec = adjustRespBo.getFinalRecommendation();
        if (finalRec != null) {
            LotteryAdjustRespBo.ComplexTicket complex = finalRec.getComplexTicket();
            if (complex != null) {
                buyRecords.add(NumberRecord.builder().recordKind(NumberRecordKind.RECOMMENDATION)
                    .type(type.name())
                    .openDate(openDate)
                    .redBalls(joinBalls(complex.getRedBalls()))
                    .blueBalls(joinBalls(complex.getBlueBalls()))
                    .totalBets(complex.getTotalBets())
                    .explanation(StringUtils.defaultIfBlank(complex.getBasis(), adjustRespBo.getConclusion()))
                    .llmCallLogId(llmCallLogId)
                    .llmTicketIndex(llmCallLogId == null ? null : buyRecords.size() + 1)
                    .createTime(now)
                    .build());
            }
        }

        if (CollectionUtils.isNotEmpty(buyRecords)) {
            numberRecords.insertIfAbsent(buyRecords);
        }
    }

    private static String joinBalls(List<Integer> balls) {
        return CollectionUtils.isEmpty(balls) ? null : StringUtils.join(balls, ",");
    }

    private static String toBallStr(Integer ball) {
        return ball == null ? null : String.valueOf(ball);
    }

    @Override
    public List<BuyRecordDto> getByOpenDate(LocalDate localDate) {
        var buyRecords = numberRecords.lambdaQuery().eq(NumberRecord::getRecordKind, NumberRecordKind.RECOMMENDATION).eq(NumberRecord::getOpenDate, localDate).list();
        return CollectionUtils.emptyIfNull(buyRecords).stream().map(
            b -> BuyRecordDto.builder().id(b.getId()).openDate(b.getOpenDate()).oriRedBalls(b.getOriRedBalls())
                .oriBlueBall(b.getOriBlueBall()).adjustedRedBalls(b.getAdjustedRedBalls())
                .adjustedBlueBall(b.getAdjustedBlueBalls())
                .redBalls(b.getRedBalls()).blueBalls(b.getBlueBalls())
                .reason(b.getExplanation()).totalBets(b.getTotalBets()).build()).toList();
    }

    @Override
    public Map<PrizeLevelEnum, List<BuyRecordVo>> statisticsHitSituations() {
        var latestRecords = Optional.ofNullable(historyRecordService.getLatestRecords(NumberUtils.INTEGER_ONE))
            .orElse(Collections.emptyList()).stream().findFirst()
            .orElseThrow(() -> new RuntimeException("未找到最新开奖记录"));
        List<Integer> integers =
            List.of(latestRecords.getNum1(), latestRecords.getNum2(), latestRecords.getNum3(), latestRecords.getNum4(),
                latestRecords.getNum5(), latestRecords.getNum6());
        var buyRecords =
            numberRecords.lambdaQuery().eq(NumberRecord::getRecordKind, NumberRecordKind.RECOMMENDATION).eq(NumberRecord::getOpenDate, latestRecords.getOpenDate()).list();

        Function<String, List<Integer>> convertFunc =
            str -> Arrays.stream(str.replace("[","").replace("]","").trim().split(","))
                .map(s ->Integer.parseInt(s.trim())).toList();
        return CollectionUtils.emptyIfNull(buyRecords).stream().map(
            r -> BuyRecordVo.builder().oriRedBalls(r.getOriRedBalls()).oriBlueBall(r.getOriBlueBall())
                .adjustedRedBalls(r.getAdjustedRedBalls()).adjustedBlueBall(r.getAdjustedBlueBalls())
                .redBalls(r.getRedBalls()).blueBalls(r.getBlueBalls()).build())
            .filter(vo -> {
                boolean oriHit = StringUtils.isNotBlank(vo.getOriRedBalls()) && StringUtils.isNotBlank(vo.getOriBlueBall())
                    && PrizeLevelEnum.checkPrize(integers, latestRecords.getSpecial(),
                    convertFunc.apply(vo.getOriRedBalls()), convertFunc.apply(vo.getOriBlueBall())).isHit();
                boolean adjustHit = StringUtils.isNotBlank(vo.getAdjustedRedBalls())
                    && StringUtils.isNotBlank(vo.getAdjustedBlueBall())
                    && PrizeLevelEnum.checkPrize(integers, latestRecords.getSpecial(),
                    convertFunc.apply(vo.getAdjustedRedBalls()), convertFunc.apply(vo.getAdjustedBlueBall())).isHit();
                boolean buyHit = StringUtils.isNotBlank(vo.getRedBalls()) && StringUtils.isNotBlank(vo.getBlueBalls())
                    && PrizeLevelEnum.checkPrize(integers, latestRecords.getSpecial(),
                    convertFunc.apply(vo.getRedBalls()), convertFunc.apply(vo.getBlueBalls())).isHit();
                return oriHit || adjustHit || buyHit;
        }).map(vo -> {
            PrizeLevelEnum oriHitPrizeLevels = StringUtils.isNotBlank(vo.getOriRedBalls())
                && StringUtils.isNotBlank(vo.getOriBlueBall())
                ? PrizeLevelEnum.checkPrize(integers, latestRecords.getSpecial(),
                convertFunc.apply(vo.getOriRedBalls()), convertFunc.apply(vo.getOriBlueBall()))
                : PrizeLevelEnum.NO_PRIZE;
            PrizeLevelEnum adjustHitPrizeLevels = StringUtils.isNotBlank(vo.getAdjustedRedBalls())
                && StringUtils.isNotBlank(vo.getAdjustedBlueBall())
                ? PrizeLevelEnum.checkPrize(integers, latestRecords.getSpecial(),
                convertFunc.apply(vo.getAdjustedRedBalls()), convertFunc.apply(vo.getAdjustedBlueBall()))
                : PrizeLevelEnum.NO_PRIZE;
            PrizeLevelEnum hitPrizeLevels = StringUtils.isNotBlank(vo.getRedBalls())
                && StringUtils.isNotBlank(vo.getBlueBalls())
                ? PrizeLevelEnum.checkPrize(integers, latestRecords.getSpecial(),
                convertFunc.apply(vo.getRedBalls()), convertFunc.apply(vo.getBlueBalls()))
                : PrizeLevelEnum.NO_PRIZE;
            Integer i = Stream.of(oriHitPrizeLevels, adjustHitPrizeLevels, hitPrizeLevels).filter(PrizeLevelEnum::isHit)
                .map(PrizeLevelEnum::getLevel).min(Comparator.naturalOrder()).orElse(null);
            return Pair.of(PrizeLevelEnum.getPrizeLevel(i), vo);
        }).collect(Collectors.groupingBy(Pair::getKey, Collectors.mapping(Pair::getValue, Collectors.toList())));
    }
}
