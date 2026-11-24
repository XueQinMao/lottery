package com.my.project.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.my.project.infrastructure.persistence.entity.NumberRecord;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface NumberRecordMapper extends BaseMapper<NumberRecord> {
    @Insert("""
        <script>
        INSERT INTO t_number_record
        (id,record_kind,record_key,open_date,red_balls,blue_balls,total_score,explanation,level,source,type,
         ori_red_balls,ori_blue_ball,adjusted_red_balls,adjusted_blue_balls,core_red_balls,total_bets,
         llm_call_log_id,llm_ticket_index,create_time,legacy_table,legacy_id)
        VALUES
        <foreach collection="rows" item="r" separator=",">
          (#{r.id},#{r.recordKind},#{r.recordKey},#{r.openDate},#{r.redBalls},#{r.blueBalls},#{r.totalScore},
           #{r.explanation},#{r.level},#{r.source},#{r.type},#{r.oriRedBalls},#{r.oriBlueBall},
           #{r.adjustedRedBalls},#{r.adjustedBlueBalls},#{r.coreRedBalls},#{r.totalBets},#{r.llmCallLogId},
           #{r.llmTicketIndex},#{r.createTime},#{r.legacyTable},#{r.legacyId})
        </foreach>
        ON DUPLICATE KEY UPDATE id = t_number_record.id
        </script>
        """)
    int insertIfAbsent(@Param("rows") List<NumberRecord> rows);
}
