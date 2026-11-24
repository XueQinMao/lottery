package com.my.project.infrastructure.persistence.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@TableName("t_number_record")
public class NumberRecord {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private NumberRecordKind recordKind;
    private String recordKey;
    private LocalDate openDate;
    private String redBalls;
    private String blueBalls;
    private BigDecimal totalScore;
    private String explanation;
    private Integer level;
    private String source;
    private String type;
    private String oriRedBalls;
    private String oriBlueBall;
    private String adjustedRedBalls;
    private String adjustedBlueBalls;
    private String coreRedBalls;
    private Integer totalBets;
    private Long llmCallLogId;
    private Integer llmTicketIndex;
    private LocalDateTime createTime;
    private String legacyTable;
    private Long legacyId;

    /** Only Python single-number records have a scalar blue ball. */
    public Integer getBlueBall() {
        return blueBalls == null ? null : Integer.valueOf(blueBalls);
    }

    public void setBlueBall(Integer blueBall) {
        blueBalls = blueBall == null ? null : blueBall.toString();
    }
}
