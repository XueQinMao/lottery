package com.my.project.infrastructure.persistence.repository;

import com.my.project.infrastructure.persistence.entity.LlmCallLog;

public interface LlmCallLogWriter {

    void insert(LlmCallLog row);
}
