package com.jstudy.inout.payment.service;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.List;
import java.util.stream.Collectors;
import com.jstudy.inout.payment.dto.AdminDepositDto;
import com.jstudy.inout.payment.repository.DepositHistoryRepository;
import com.jstudy.inout.payment.repository.DepositAccountRepository;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AdminDepositService {

    private final DepositHistoryRepository depositHistoryRepository;
    private final DepositAccountRepository depositAccountRepository;

    public AdminDepositDto.ListResponse getAdminDepositHistory(Long storeId, String type, String keyword, Pageable pageable) {
        
        long totalBalance = depositAccountRepository.calculateTotalDepositBalance();        
        // 달의 시작을 여기서 정한다: DB의 시각은 UTC라, 쿼리에서 이번 달을 고르면 매달 1일 0~9시 거래가 빠진다
        YearMonth thisMonth = YearMonth.now();
        LocalDateTime from = thisMonth.atDay(1).atStartOfDay();
        LocalDateTime until = thisMonth.plusMonths(1).atDay(1).atStartOfDay();
        long monthlyCharge = depositHistoryRepository.sumCharge(from, until);
        long monthlyUsage = depositHistoryRepository.sumUsage(from, until);

        AdminDepositDto.Summary summary = AdminDepositDto.Summary.builder()
                .totalBalance(totalBalance)
                .monthlyCharge(monthlyCharge)
                .monthlyUsage(monthlyUsage)
                .build();

        Page<AdminDepositDto.HistoryItem> historyPage = depositHistoryRepository
                .findAdminHistoriesByFilters(storeId, type, keyword, pageable)
                .map(history -> AdminDepositDto.HistoryItem.builder()
                        .id(history.getId())                       
                        .storeName(storeNameOf(history.getDepositAccount()))                         
                        .type(history.getType().name()) 
                        .amount(history.getAmount())
                        .balanceAfter(history.getBalanceAfter() != null
                                ? history.getBalanceAfter() : history.getDepositAccount().getBalance())                        
                        .description(history.getDescription()) 
                        .createdAt(history.getCreatedAt())
                        .build());

        return AdminDepositDto.ListResponse.builder()
                .summary(summary)
                .histories(historyPage)
                .build();
    }
    
    
    public List<AdminDepositDto.FranchiseeInfo> getFranchiseeList() {

        return depositAccountRepository.findAllWithUserAndStore().stream()
                .map(account -> {
               
                    String storeName = (account.getUser().getStore() != null) 
                            ? account.getUser().getStore().getName() 
                            : "본사/미지정";

                    return AdminDepositDto.FranchiseeInfo.builder()
                            .userId(account.getUser().getId())
                            .userName(account.getUser().getName())
                            .email(account.getUser().getEmail()) 
                            .storeName(storeName) 
                            .build();
                })
                .collect(Collectors.toList());
    }
    
    /** 거래 이력에 보일 가맹점 이름: 매장명 → 점주 이름 순으로 */
    private static String storeNameOf(com.jstudy.inout.payment.entity.DepositAccount account) {
        if (account.getStore() != null) return account.getStore().getName();
        if (account.getUser() != null) return account.getUser().getName();
        return "-";
    }
}
