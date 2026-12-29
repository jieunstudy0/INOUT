package com.jstudy.inout.delivery.scheduler;

import java.time.LocalDateTime;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import com.jstudy.inout.delivery.service.DeliveryService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Component
@RequiredArgsConstructor
public class DeliveryScheduler {

    private final DeliveryService deliveryService;


    @Scheduled(cron = "0 0 9 * * *") 
    public void autoCompleteOldDeliveries() {
        LocalDateTime threshold = LocalDateTime.now().minusDays(7);
        log.info("배송 자동 완료 스케줄러 실행 (기준일시: {})", threshold);
        int completed = deliveryService.autoCompleteShippedBefore(threshold);
        log.info("배송 자동 완료 스케줄러 종료 ({}건)", completed);
    }
}