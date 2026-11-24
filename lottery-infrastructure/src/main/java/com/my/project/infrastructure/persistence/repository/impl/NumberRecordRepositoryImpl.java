package com.my.project.infrastructure.persistence.repository.impl;

import cn.hutool.crypto.digest.DigestUtil;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.my.project.infrastructure.persistence.entity.NumberRecord;
import com.my.project.infrastructure.persistence.mapper.NumberRecordMapper;
import com.my.project.infrastructure.persistence.repository.NumberRecordRepository;
import org.springframework.util.CollectionUtils;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collection;

@Service
public class NumberRecordRepositoryImpl extends ServiceImpl<NumberRecordMapper, NumberRecord>
        implements NumberRecordRepository {
    private static final int INSERT_BATCH_SIZE = 500;

    @Override
    public void insertIfAbsent(Collection<NumberRecord> rows) {
        if (CollectionUtils.isEmpty(rows)) {
            return;
        }
        var batch = new ArrayList<NumberRecord>(INSERT_BATCH_SIZE);
        for (var row : rows) {
            if (row.getRecordKind() == null) {
                throw new IllegalArgumentException("号码记录缺少业务来源");
            }
            if (row.getId() == null) {
                row.setId(IdWorker.getId());
            }
            if (row.getRecordKey() == null) {
                row.setRecordKey(identity(row));
            }
            batch.add(row);
            if (batch.size() == INSERT_BATCH_SIZE) {
                baseMapper.insertIfAbsent(batch);
                batch.clear();
            }
        }
        if (!batch.isEmpty()) {
            baseMapper.insertIfAbsent(batch);
        }
    }

    private static String identity(NumberRecord row) {
        return switch (row.getRecordKind()) {
            case PYTHON_SELECTION -> "selection:" + row.getId();
            case PYTHON_HIT -> "hit:" + DigestUtil.sha256Hex(String.join("|", row.getOpenDate().toString(),
                row.getRedBalls(), row.getBlueBalls()));
            case RECOMMENDATION -> row.getLlmCallLogId() != null && row.getLlmTicketIndex() != null
                ? "llm:" + row.getLlmCallLogId() + ":" + row.getLlmTicketIndex()
                : "recommendation:" + row.getId();
        };
    }
}
