package com.my.project.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.IService;
import com.my.project.infrastructure.persistence.entity.LlmCallLog;
import com.my.project.infrastructure.persistence.entity.LlmCallType;
import com.my.project.infrastructure.persistence.mapper.LlmCallLogMapper.ReviewCall;
import com.my.project.infrastructure.persistence.mapper.LlmCallLogMapper.ReviewSample;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface LlmCallLogRepository extends IService<LlmCallLog> {

    Page<LlmCallLog> findPage(int page, int size, LlmCallType type);

    Optional<LlmCallLog> findById(long id);

    List<ReviewCall> findReviewCalls(LocalDate from, LocalDate through);

    List<ReviewSample> findReviewSamples(LocalDate through);
}
