package com.jstudy.inout.dashboard.service;

import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.dashboard.dto.DashboardOwnerResponse;
import com.jstudy.inout.delivery.entity.DeliveryStatus;
import com.jstudy.inout.delivery.repository.DeliveryRepository;
import com.jstudy.inout.order.entity.OrderStatus;
import com.jstudy.inout.order.repository.OrderRequestRepository;
import com.jstudy.inout.payment.repository.DepositAccountRepository;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DashboardOwnerService {

    private final UserRepository userRepository;
    private final OrderRequestRepository orderRequestRepository;
    private final DeliveryRepository deliveryRepository;
    private final DepositAccountRepository depositAccountRepository;

    public DashboardOwnerResponse getSummary(Long ownerUserId) {
        User owner = userRepository.findById(ownerUserId)
                .orElseThrow(() -> new InoutException(ErrorCode.USER_NOT_FOUND));

        if (owner.getStore() == null) {
            throw new InoutException(ErrorCode.STORE_REQUIRED);
        }

        Long storeId = owner.getStore().getId();
        LocalDateTime startOfDay = LocalDate.now().atStartOfDay();
        LocalDateTime startOfMonth = LocalDate.now().withDayOfMonth(1).atStartOfDay();

        long depositBalance = depositAccountRepository.findByStoreId(storeId)
                .map(account -> account.getBalance())
                .orElse(0L);

        return DashboardOwnerResponse.builder()
                .ownerName(owner.getName())
                .storeName(owner.getStore().getName())
                .storeId(storeId)
                .depositBalance(depositBalance)
                .draftCount(orderRequestRepository.countByStoreIdAndStatus(storeId, OrderStatus.REQUESTED))
                .draftAmount(orderRequestRepository.sumDraftAmountByStore(storeId))
                .monthOrderAmount(orderRequestRepository.sumSentAmountByStore(
                        storeId, startOfMonth, startOfMonth.plusMonths(1), OrderStatus.SENT_TO_HQ))
                .lastMonthOrderAmount(orderRequestRepository.sumSentAmountByStore(
                        storeId, startOfMonth.minusMonths(1), startOfMonth, OrderStatus.SENT_TO_HQ))
                .pendingOrderCount(orderRequestRepository.countByStoreIdAndStatus(storeId, OrderStatus.ORDERED))
                .readyDeliveryCount(deliveryRepository.countByStoreIdAndStatus(storeId, DeliveryStatus.READY))
                .shippingDeliveryCount(deliveryRepository.countByStoreIdAndStatus(storeId, DeliveryStatus.SHIPPING))
                .arrivedTodayCount(deliveryRepository.countArrivedByStore(storeId, startOfDay))
                .build();
    }
}
