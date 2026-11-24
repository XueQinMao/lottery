package com.my.project.application.predict;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.my.project.application.config.LotteryModelProperties;
import com.my.project.application.predict.impl.NumberPredictionServiceImpl;
import com.my.project.application.predict.impl.NumberSettlementServiceImpl;
import com.my.project.application.selection.SmartSelectService;
import com.my.project.infrastructure.persistence.entity.HistoryRecord;
import com.my.project.infrastructure.persistence.entity.NumberRecord;
import com.my.project.infrastructure.persistence.entity.NumberRecordKind;
import com.my.project.infrastructure.persistence.repository.HistoryRecordRepository;
import com.my.project.infrastructure.persistence.repository.NumberRecordRepository;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class NumberRecordBusinessTest {
    @TempDir Path directory;
    private final NumberRecordRepository records = mock(NumberRecordRepository.class);
    private final HistoryRecordRepository history = mock(HistoryRecordRepository.class);
    private final SmartSelectService selection = mock(SmartSelectService.class);
    private final LocalDate date = LocalDate.of(2026, 12, 6);
    private NumberSettlementServiceImpl settlement;

    @BeforeEach
    void setup() {
        var assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "number-record-test");
        TableInfoHelper.initTableInfo(assistant, NumberRecord.class);
        TableInfoHelper.initTableInfo(assistant, HistoryRecord.class);
        var properties = new LotteryModelProperties();
        properties.setPath(directory.toString());
        settlement = new NumberSettlementServiceImpl(records, history, properties, selection);
        when(history.getOne(any(Wrapper.class))).thenReturn(HistoryRecord.builder().openDate(date)
            .num1(1).num2(2).num3(3).num4(4).num5(5).num6(6).special(10).build());
        when(records.list(any(Wrapper.class))).thenReturn(List.of());
    }

    @Test
    void predictionCleanupCannotDeleteRecommendationsOrTrainingSamples() {
        new NumberPredictionServiceImpl(records, history).deleteByOpenDate(date);
        var query = ArgumentCaptor.forClass(Wrapper.class);
        verify(records).remove(query.capture());
        var condition = (com.baomidou.mybatisplus.core.conditions.AbstractWrapper<?, ?, ?>) query.getValue();
        assertTrue(condition.getSqlSegment().contains("record_kind"));
        assertTrue(condition.getParamNameValuePairs().containsValue(NumberRecordKind.PYTHON_SELECTION));
        assertTrue(condition.getParamNameValuePairs().containsValue(date));
        assertThrows(IllegalArgumentException.class,
            () -> new NumberPredictionServiceImpl(records, history).deleteByOpenDate(null));
    }

    @Test
    void archivesFileSamplesIntoPythonHitScopeAndOnlyThenRemovesInput() throws Exception {
        Path input = sampleFile("2026-12-06|1,2,3,4,5,6|10#{\"probability\":0.8,\"reason\":\"sample\"}\n");
        var inserted = new ArrayList<NumberRecord>();
        doAnswer(call -> { inserted.addAll(call.<Collection<NumberRecord>>getArgument(0)); return null; })
            .when(records).insertIfAbsent(anyCollection());
        settlement.archiveHits(date);
        assertEquals(1, inserted.size());
        assertEquals(NumberRecordKind.PYTHON_HIT, inserted.getFirst().getRecordKind());
        assertEquals(1, inserted.getFirst().getLevel());
        assertEquals("file", inserted.getFirst().getSource());
        assertFalse(Files.exists(input));
        verify(selection).refreshWeightConfig();
    }

    @Test
    void databaseFailurePreservesInputForRetryAndDoesNotRefreshWeights() throws Exception {
        Path input = sampleFile("2026-12-06|1,2,3,4,5,6|10#{\"probability\":0.8}\n");
        doThrow(new IllegalStateException("database unavailable")).when(records).insertIfAbsent(anyCollection());
        assertThrows(IllegalStateException.class, () -> settlement.archiveHits(date));
        assertTrue(Files.exists(input));
        verifyNoInteractions(selection);
    }

    @Test
    void invalidFileCannotBeSilentlyDiscarded() throws Exception {
        Path input = sampleFile("invalid-line\n");
        assertThrows(IllegalArgumentException.class, () -> settlement.archiveHits(date));
        assertTrue(Files.exists(input));
        verifyNoInteractions(selection);
    }

    private Path sampleFile(String text) throws Exception {
        Path input = directory.resolve(date + "_预测结果.txt");
        Files.writeString(input, text);
        return input;
    }
}
