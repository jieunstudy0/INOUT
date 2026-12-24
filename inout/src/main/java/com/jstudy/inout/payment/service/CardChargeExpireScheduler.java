package com.jstudy.inout.payment.service;

import com.jstudy.inout.payment.repository.CardChargeRepository;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 결제창을 열고 그냥 닫아 '결제 대기'로 남은 카드 충전 주문을 하루 뒤 실패로 닫는다 (매시 10분).
 * 결제사는 결제창 인증 뒤 10분 안에 승인하지 않으면 결제를 만료시키므로, 하루가 지난 주문은 승인될 수 없다.
 * '승인 중'(결과를 모르는 주문)은 돈이 나갔을 수 있어 여기서 닫지 않는다 ({@link CardChargeReconcileScheduler}가 결제사 기록을 보고 마무리한다).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CardChargeExpireScheduler {

    static final long EXPIRE_HOURS = 24;
    static final String MESSAGE = "결제창을 닫아 결제하지 않은 주문입니다. 카드에서 돈은 빠져나가지 않았습니다.";

    private final CardChargeRepository cardChargeRepository;

    @Scheduled(cron = "0 10 * * * ?", zone = "Asia/Seoul")
    @Transactional
    public void expireAbandoned() {
        int closed = expireBefore(LocalDateTime.now().minusHours(EXPIRE_HOURS));
        if (closed > 0) {
            log.info("[카드 충전] 결제 대기로 남은 주문 {}건을 실패(EXPIRED)로 닫았습니다.", closed);
        }
    }

    @Transactional
    public int expireBefore(LocalDateTime before) {
        return cardChargeRepository.expireReady(before, MESSAGE);
    }
}
