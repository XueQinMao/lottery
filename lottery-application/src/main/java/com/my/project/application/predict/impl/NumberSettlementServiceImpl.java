package com.my.project.application.predict.impl;

import com.alibaba.fastjson2.JSON;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.my.project.application.config.LotteryModelProperties;
import com.my.project.application.enums.PrizeLevelEnum;
import com.my.project.application.learning.DrawDeadline;
import com.my.project.application.predict.NumberSettlementService;
import com.my.project.application.predict.vo.PredictHitRecordVo;
import com.my.project.application.selection.SmartSelectService;
import com.my.project.infrastructure.persistence.entity.HistoryRecord;
import com.my.project.infrastructure.persistence.entity.NumberRecord;
import com.my.project.infrastructure.persistence.entity.NumberRecordKind;
import com.my.project.infrastructure.persistence.repository.HistoryRecordRepository;
import com.my.project.infrastructure.persistence.repository.NumberRecordRepository;
import com.my.project.python.bo.ModelPredictOutputBo;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** Settles Python selections and file samples into the same idempotent number store. */
@Service
@RequiredArgsConstructor
public class NumberSettlementServiceImpl implements NumberSettlementService {
    private static final int BATCH_SIZE = 500;
    private final NumberRecordRepository records;
    private final HistoryRecordRepository history;
    private final LotteryModelProperties properties;
    private final SmartSelectService selection;

    @Override
    public void archiveHits(LocalDate openDate) {
        var draw = history.getOne(Wrappers.lambdaQuery(HistoryRecord.class).eq(HistoryRecord::getOpenDate, openDate));
        if (draw == null) {
            throw new IllegalArgumentException("该期尚无开奖记录：" + openDate);
        }
        archiveSelections(openDate, draw);
        Path source = Path.of(properties.getPath(), openDate + "_预测结果.txt");
        archiveFile(source, openDate, draw);
        selection.refreshWeightConfig();
        // Keep input files until all writes and the weight refresh succeed.
        try {
            Files.deleteIfExists(source);
            Files.deleteIfExists(Path.of(properties.getPath(), openDate + "_cache_persistence.txt"));
        } catch (IOException failure) {
            throw new UncheckedIOException("预测样本归档完成，但清理源文件失败", failure);
        }
    }

    private void archiveSelections(LocalDate date, HistoryRecord draw) {
        Long cursor = null;
        while (true) {
            var query = Wrappers.lambdaQuery(NumberRecord.class)
                .eq(NumberRecord::getRecordKind, NumberRecordKind.PYTHON_SELECTION)
                .eq(NumberRecord::getOpenDate, date).gt(cursor != null, NumberRecord::getId, cursor)
                .orderByAsc(NumberRecord::getId).last("LIMIT " + BATCH_SIZE);
            var rows = records.list(query);
            if (rows.isEmpty()) {
                return;
            }
            records.insertIfAbsent(rows.stream().map(row -> hit(row, draw, null))
                .filter(java.util.Objects::nonNull).toList());
            cursor = rows.getLast().getId();
        }
    }

    private void archiveFile(Path path, LocalDate date, HistoryRecord draw) {
        if (!Files.exists(path)) {
            return;
        }
        var batch = new ArrayList<NumberRecord>(BATCH_SIZE);
        try (var reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            String line;
            while ((line = reader.readLine()) != null) {
                var parts = line.split("#", 2);
                if (parts.length != 2) {
                    throw new IllegalArgumentException("预测样本格式错误，保留文件等待处理：" + path.getFileName());
                }
                var key = parts[0].split("\\|", -1);
                if (key.length != 3 || !date.toString().equals(key[0])) {
                    throw new IllegalArgumentException("预测样本日期或号码键不匹配");
                }
                var output = JSON.parseObject(parts[1], ModelPredictOutputBo.class);
                if (output == null) {
                    throw new IllegalArgumentException("预测样本结果为空");
                }
                var row = NumberRecord.builder().openDate(date).redBalls(key[1]).blueBalls(key[2])
                    .totalScore(output.getProbability()).explanation(output.getReason()).build();
                var hit = hit(row, draw, "file");
                if (hit != null) {
                    batch.add(hit);
                }
                if (batch.size() == BATCH_SIZE) {
                    records.insertIfAbsent(batch);
                    batch.clear();
                }
            }
            records.insertIfAbsent(batch);
        } catch (IOException failure) {
            throw new UncheckedIOException("读取预测样本失败，保留文件等待重试", failure);
        }
    }

    private static NumberRecord hit(NumberRecord row, HistoryRecord draw, String source) {
        var reds = Arrays.stream(row.getRedBalls().split(",", -1)).map(String::strip).map(Integer::valueOf).toList();
        var winning = List.of(draw.getNum1(), draw.getNum2(), draw.getNum3(), draw.getNum4(), draw.getNum5(), draw.getNum6());
        var prize = PrizeLevelEnum.checkPrize(winning, draw.getSpecial(), reds, List.of(row.getBlueBall()));
        if (!prize.isHit()) {
            return null;
        }
        return NumberRecord.builder().recordKind(NumberRecordKind.PYTHON_HIT).openDate(row.getOpenDate())
            .redBalls(row.getRedBalls()).blueBalls(row.getBlueBalls()).totalScore(row.getTotalScore())
            .explanation(row.getExplanation()).level(prize.getLevel()).source(source).totalBets(1)
            .createTime(row.getCreateTime() == null ? LocalDateTime.now(DrawDeadline.ZONE) : row.getCreateTime()).build();
    }

    @Override
    public Map<PrizeLevelEnum, List<PredictHitRecordVo>> getHitsByPrizeLevel(LocalDate date) {
        return records.list(Wrappers.lambdaQuery(NumberRecord.class)
                .eq(NumberRecord::getRecordKind, NumberRecordKind.PYTHON_HIT).eq(NumberRecord::getOpenDate, date))
            .stream().filter(row -> row.getLevel() != null && row.getLevel() >= 1 && row.getLevel() <= 6)
            .collect(Collectors.groupingBy(row -> PrizeLevelEnum.getPrizeLevel(row.getLevel()),
                Collectors.mapping(NumberSettlementServiceImpl::view, Collectors.toList())));
    }

    private static PredictHitRecordVo view(NumberRecord row) {
        return PredictHitRecordVo.builder().id(row.getId()).openDate(row.getOpenDate()).redBalls(row.getRedBalls())
            .blueBall(row.getBlueBall()).totalScore(row.getTotalScore()).level(row.getLevel())
            .explanation(row.getExplanation()).source(row.getSource()).createTime(row.getCreateTime()).build();
    }
}
