package com.my.project.application;

import com.my.project.infrastructure.persistence.entity.HistoryRecord;
import com.my.project.infrastructure.persistence.repository.HistoryRecordRepository;
import jakarta.annotation.Resource;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

@SpringBootTest
public class KillUtilsTest {

    @Resource
    private HistoryRecordRepository historyRecordRepository;

    @Test
    public void test(){
        List<HistoryRecord> windows =
            historyRecordRepository.lambdaQuery().orderByDesc(HistoryRecord::getOpenDate).last(" limit 50").list();
        AtomicInteger count = new AtomicInteger(0);
        windows.forEach(w -> {
            HistoryRecord one =
                historyRecordRepository.lambdaQuery().eq(HistoryRecord::getPeriod, Integer.parseInt(w.getPeriod()) - 1)
                    .one();
            List<Integer> nums =
                List.of(one.getNum1(), one.getNum2(), one.getNum3(), one.getNum4(), one.getNum5(), one.getNum6(), one.getSpecial());
            if(nums.contains(w.getSpecial())){
                count.addAndGet(1);
            }
            System.out.println("第"+w.getPeriod()+"期篮球"+nums.contains(w.getSpecial()));
        });
        System.out.println("篮球错杀率："+count.get()+"/50");
    }
}
