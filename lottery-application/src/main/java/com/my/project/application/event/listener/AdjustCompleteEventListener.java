package com.my.project.application.event.listener;

import com.my.project.application.event.AdjustCompleteEvent;
import com.my.project.application.selection.NumberRecommendationService;
import com.my.project.application.selection.enums.BuyRecordType;
import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * AdjustCompleteEventListener
 *
 * <p>调优完成后落库购彩记录。
 *
 * @author 刘强
 * @version 2026/08/10 17:02
 **/
@Component
@Slf4j
@AllArgsConstructor
public class AdjustCompleteEventListener {

    private final NumberRecommendationService buyRecordService;

    @EventListener
    public void handleEvent(AdjustCompleteEvent event) {
        buyRecordService.batchSave(event.getAdjustRespBo(), event.getDrawDate(), BuyRecordType.MANUAL,
            event.getLlmCallLogId());
    }
}
