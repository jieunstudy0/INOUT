package com.jstudy.inout.stock.service;

import com.jstudy.inout.notification.entity.NotificationType;
import com.jstudy.inout.notification.service.NotificationEvent.Target;
import com.jstudy.inout.notification.service.Notifier;
import com.jstudy.inout.stock.entity.StoreStock;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 매장 재고가 안전재고 이하로 내려간 순간, 그 매장의 점주와 직원에게 알린다. */
@Component
@RequiredArgsConstructor
public class LowStockNotifier {

    private final Notifier notifier;

    /**
     * @param fell    이번 일로 부족해진 재고 ({@link StoreStock#fallsLowBy}). 여러 개여도 알림은 한 번만 보낸다
     * @param actorId 재고를 줄인 사람. 이미 알고 있으므로 보내지 않는다
     */
    public void notifyFell(Long storeId, Long actorId, List<StoreStock> fell) {
        if (fell.isEmpty()) {
            return;
        }
        StoreStock first = fell.get(0);
        String name = first.getItem().getName();
        boolean one = fell.size() == 1;
        notifier.send(NotificationType.STOCK_LOW,
                "재고 부족: " + name + (one ? "" : " 외 " + (fell.size() - 1) + "품목"),
                one ? String.format("%d개 남았습니다 (기준 %d개). 발주가 필요한지 확인해 주세요.", first.getQuantity(), first.getMinStockLevel())
                        : "발주가 필요한지 매장 재고에서 확인해 주세요.",
                actorId,
                Target.storeOwners(storeId, "/owner/store-stocks"),
                Target.storeEmployees(storeId, "/emp/stock-use"));
    }
}
