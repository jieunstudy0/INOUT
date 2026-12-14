package com.jstudy.inout.dashboard.service;

import java.time.LocalDate;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.dashboard.dto.DashboardEmpResponse;
import com.jstudy.inout.leave.service.AnnualLeaveService;
import com.jstudy.inout.order.repository.CartDetailRepository;
import com.jstudy.inout.payment.service.DepositEmpService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DashboardEmpService {

    private final UserRepository userRepository;
    private final DepositEmpService depositEmpService;
    private final AnnualLeaveService annualLeaveService;
    private final CartDetailRepository cartDetailRepository;

    public DashboardEmpResponse getSummary(Long userId) {
        User user = userRepository.findById(userId).orElseThrow();

        return DashboardEmpResponse.builder()
                .userName(user.getName())
                .storeName(user.getStore() != null ? user.getStore().getName() : "본사")
                .depositBalance(depositEmpService.getMyDepositHistory(userId, PageRequest.of(0, 1)).getCurrentBalance())
                .remainingLeaveDays(annualLeaveService.getRemainingLeaveDays(userId))
                .grantedLeaveDays(AnnualLeaveService.DEFAULT_ANNUAL_LEAVE_DAYS)
                .employment(DashboardEmpResponse.Employment.of(user.getHireDate(), LocalDate.now()))
                .cartItemCount(cartDetailRepository.countCartItemsByUserId(userId))
                .build();
    }
}
