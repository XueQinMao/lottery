package com.my.project.infrastructure.persistence.repository.impl;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.my.project.infrastructure.persistence.entity.LlmCallLog;
import com.my.project.infrastructure.persistence.entity.LlmCallType;
import com.my.project.infrastructure.persistence.mapper.LlmCallLogMapper;
import com.my.project.infrastructure.persistence.mapper.LlmCallLogMapper.ReviewCall;
import com.my.project.infrastructure.persistence.mapper.LlmCallLogMapper.ReviewSample;
import com.my.project.infrastructure.persistence.repository.LlmCallLogRepository;
import com.my.project.infrastructure.persistence.repository.LlmCallLogWriter;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Service
public class LlmCallLogRepositoryImpl extends ServiceImpl<LlmCallLogMapper, LlmCallLog>
    implements LlmCallLogRepository, LlmCallLogWriter {

    @Override
    public Page<LlmCallLog> findPage(int page, int size, LlmCallType type) {
        return lambdaQuery()
            .select(LlmCallLog::getId, LlmCallLog::getCallType, LlmCallLog::getClientName, LlmCallLog::getModelName,
                LlmCallLog::getStartedAt, LlmCallLog::getDurationMs, LlmCallLog::getStatus,
                LlmCallLog::getHttpStatus, LlmCallLog::getInputTokens, LlmCallLog::getOutputTokens,
                LlmCallLog::getTotalTokens)
            .eq(type != null, LlmCallLog::getCallType, type)
            .orderByDesc(LlmCallLog::getStartedAt, LlmCallLog::getId)
            .page(Page.of(page, size));
    }

    @Override
    public Optional<LlmCallLog> findById(long id) {
        return Optional.ofNullable(getById(id));
    }

    @Override
    public List<ReviewCall> findReviewCalls(LocalDate from, LocalDate through) {
        return getBaseMapper().findReviewCalls(from, through);
    }

    @Override
    public List<ReviewSample> findReviewSamples(LocalDate through) {
        return getBaseMapper().findReviewSamples(through);
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void insert(LlmCallLog row) {
        getBaseMapper().insert(row);
    }
}
