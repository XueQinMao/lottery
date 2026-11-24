package com.my.project.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.my.project.infrastructure.persistence.entity.LlmCallLog;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.AutomapConstructor;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

@Mapper
public interface LlmCallLogMapper extends BaseMapper<LlmCallLog> {
    @Select("""
        SELECT b.open_date AS openDate, l.id AS id, l.finished_at AS finishedAt, l.model_name AS modelName
        FROM t_number_record b
        JOIN t_llm_call_log l ON l.id = b.llm_call_log_id
        WHERE b.record_kind = 'RECOMMENDATION' AND b.open_date BETWEEN #{from} AND #{through}
          AND b.llm_ticket_index = 1 AND l.status = 'SUCCESS'
        ORDER BY b.open_date DESC, l.finished_at, l.id
        """)
    List<ReviewCall> findReviewCalls(@Param("from") LocalDate from, @Param("through") LocalDate through);

    @Select("""
        SELECT h.open_date AS openDate, MIN(l.finished_at) AS firstFinishedAt
        FROM t_number_record b
        JOIN t_history_record h ON h.open_date = b.open_date
        JOIN t_llm_call_log l ON l.id = b.llm_call_log_id
        WHERE b.record_kind = 'RECOMMENDATION' AND h.open_date <= #{through}
          AND b.llm_ticket_index = 1 AND l.status = 'SUCCESS' AND l.finished_at IS NOT NULL
        GROUP BY h.period, h.open_date
        """)
    List<ReviewSample> findReviewSamples(@Param("through") LocalDate through);

    record ReviewSample(LocalDate openDate, Instant firstFinishedAt) { }

    record ReviewCall(LocalDate openDate, Long id, Instant finishedAt, String modelName) {
        @AutomapConstructor
        public ReviewCall { }

        public ReviewCall(LocalDate openDate, Long id, Instant finishedAt) {
            this(openDate, id, finishedAt, null);
        }
    }
}
