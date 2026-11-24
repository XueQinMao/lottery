package com.my.project.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.extension.service.IService;
import com.my.project.infrastructure.persistence.entity.NumberRecord;

import java.util.Collection;

public interface NumberRecordRepository extends IService<NumberRecord> {
    void insertIfAbsent(Collection<NumberRecord> rows);
}
