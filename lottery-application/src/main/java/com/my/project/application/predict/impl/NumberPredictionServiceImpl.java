package com.my.project.application.predict.impl;

import cn.hutool.core.collection.CollectionUtil;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.my.project.infrastructure.persistence.repository.HistoryRecordRepository;
import com.my.project.infrastructure.persistence.repository.NumberRecordRepository;
import com.my.project.infrastructure.persistence.entity.HistoryRecord;
import com.my.project.infrastructure.persistence.entity.NumberRecord;
import com.my.project.infrastructure.persistence.entity.NumberRecordKind;
import com.my.project.application.learning.DrawDeadline;
import com.my.project.python.bo.ModelPredictOutputBo;
import com.my.project.application.predict.NumberPredictionService;
import com.my.project.application.predict.vo.PredictRecordVo;
import lombok.AllArgsConstructor;
import org.apache.commons.collections4.MapUtils;
import org.apache.commons.lang3.tuple.Pair;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * NumberPredictionServiceImpl
 *
 * @author 刘强
 * @version 2025/10/31 17:12
 **/
@Service
@Primary
@AllArgsConstructor
public class NumberPredictionServiceImpl implements NumberPredictionService {

    private final NumberRecordRepository numberRecords;

    private final HistoryRecordRepository historyRecordRepository;

    @Override
    @Transactional
    public void deleteByOpenDate(LocalDate openDate) {
        if (openDate == null) {
            throw new IllegalArgumentException("清理预测结果必须指定开奖日期");
        }
        numberRecords.remove(Wrappers.lambdaQuery(NumberRecord.class)
            .eq(NumberRecord::getRecordKind, NumberRecordKind.PYTHON_SELECTION)
            .eq(NumberRecord::getOpenDate, openDate));
    }

    @Override
    public IPage<PredictRecordVo> findPage(IPage<PredictRecordVo> page, LocalDate openDate) {
        Page<NumberRecord> predictResultPage = new Page<>(page.getCurrent(), page.getSize());
        Page<NumberRecord> resultPage = numberRecords.lambdaQuery().eq(NumberRecord::getRecordKind, NumberRecordKind.PYTHON_SELECTION).eq(NumberRecord::getBlueBalls, "10")
            .eq(Objects.nonNull(openDate), NumberRecord::getOpenDate, openDate)
            .orderBy(true, false, NumberRecord::getTotalScore).page(predictResultPage);
        HistoryRecord historyRecord =
            historyRecordRepository.lambdaQuery().eq(HistoryRecord::getOpenDate, openDate).one();
        return page.setRecords(convertPredictRecordDto(resultPage.getRecords(), Pair.of(
            List.of(historyRecord.getNum1(), historyRecord.getNum2(), historyRecord.getNum3(), historyRecord.getNum4(),
                historyRecord.getNum5(), historyRecord.getNum6()), List.of(historyRecord.getSpecial()))));
    }

    @Override
    @Transactional
    public void saveBatch(Map<String, ModelPredictOutputBo> predictRecords, LocalDate openDate) {
        if(MapUtils.isEmpty(predictRecords)){
            return;
        }
        var list = predictRecords.entrySet().stream().map(entry -> {
            String[] split = entry.getKey().split("\\|");
            NumberRecord predictRecord = new NumberRecord();
            predictRecord.setRecordKind(NumberRecordKind.PYTHON_SELECTION);
            predictRecord.setTotalBets(1);
            predictRecord.setOpenDate(openDate);
            predictRecord.setRedBalls(split[1]);
            predictRecord.setBlueBall(Integer.parseInt(split[2]));
            predictRecord.setTotalScore(entry.getValue().getProbability());
            predictRecord.setExplanation(entry.getValue().getReason());
            predictRecord.setCreateTime(LocalDateTime.now(DrawDeadline.ZONE));
            return predictRecord;
        }).toList();

        numberRecords.insertIfAbsent(list);
    }

    private List<PredictRecordVo> convertPredictRecordDto(List<NumberRecord> results,
        Pair<List<Integer>, List<Integer>> winPair) {
        return CollectionUtil.emptyIfNull(results).stream().map(result -> {
            PredictRecordVo dto = new PredictRecordVo();
            dto.setId(result.getId());
            dto.setOpenDate(result.getOpenDate());
            dto.setRecommendedDate(result.getCreateTime());
            dto.setWinningRedNumbers(winPair.getLeft());
            dto.setWinningBlueNumbers(winPair.getRight());
            dto.setRedContrasts(convertReds(winPair.getLeft(), result));
            dto.setBlueContrasts(convertBlues(winPair.getRight(), result));
            dto.setHitCount(dto.getRedContrasts().stream().filter(Pair::getRight).count());
            dto.setHitRate(new BigDecimal(dto.getHitCount()).divide(BigDecimal.valueOf(6), 2, RoundingMode.HALF_UP));
            dto.setExplanation(result.getExplanation());
            dto.setTotalScore(result.getTotalScore());
            return dto;
        }).sorted(Comparator.comparing(PredictRecordVo::getHitRate).reversed()).collect(Collectors.toList());
    }

    private List<Pair<Integer, Boolean>> convertBlues(List<Integer> winNumbers, NumberRecord result) {
        return Stream.of(result.getBlueBall()).map(number -> buildPair(winNumbers, number))
            .collect(Collectors.toList());
    }

    private List<Pair<Integer, Boolean>> convertReds(List<Integer> winNumbers, NumberRecord result) {
        return Arrays.stream(result.getRedBalls().split(",")).map(Integer::parseInt)
            .map(number -> buildPair(winNumbers, number)).collect(Collectors.toList());
    }

    private Pair<Integer, Boolean> buildPair(List<Integer> winNumbers, int number) {
        return Pair.of(number, winNumbers.stream().anyMatch(hitNumber -> hitNumber == number));
    }
}
