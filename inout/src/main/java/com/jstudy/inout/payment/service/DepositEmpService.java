package com.jstudy.inout.payment.service;

import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.auth.util.UserDisplayNames;
import com.jstudy.inout.payment.dto.DepositEmpDto;
import com.jstudy.inout.payment.entity.DepositAccount;
import com.jstudy.inout.payment.entity.DepositHistory;
import com.jstudy.inout.payment.entity.TransactionType;
import com.jstudy.inout.payment.repository.DepositAccountRepository;
import com.jstudy.inout.payment.repository.DepositHistoryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DepositEmpService {

    private final DepositAccountRepository accountRepository;
    private final DepositHistoryRepository historyRepository;
    private final UserRepository userRepository;

    /**
     * 직원 조회는 매장 지갑 기준 (결제와 동일).
     * 개인 계좌가 있으면 우선, 없으면 소속 매장 계좌로 폴백.
     */
    public DepositEmpDto.HistoryResponse getMyDepositHistory(Long userId, Pageable pageable) {
        return toHistoryResponse(myAccount(userId).orElse(null), pageable);
    }

    /** 직원 [매장 예치금]에 보이는 계좌: 개인 계좌가 있으면 그것, 없으면 소속 매장 계좌 */
    public java.util.Optional<DepositAccount> myAccount(Long userId) {
        java.util.Optional<DepositAccount> own = accountRepository.findByUserId(userId);
        if (own.isPresent()) return own;
        return userRepository.findById(userId)
                .filter(user -> user.getStore() != null)
                .flatMap(user -> accountRepository.findByStoreId(user.getStore().getId()));
    }

    public DepositEmpDto.HistoryResponse getStoreDepositHistory(Long storeId, Pageable pageable) {
        DepositAccount account = accountRepository.findByStoreId(storeId)
                .orElse(null);
        return toHistoryResponse(account, pageable);
    }

    private DepositEmpDto.HistoryResponse toHistoryResponse(DepositAccount account, Pageable pageable) {
        if (account == null) {
            return DepositEmpDto.HistoryResponse.builder()
                    .currentBalance(0L)
                    .histories(Page.empty(pageable))
                    .build();
        }

        Page<DepositHistory> historyPage = historyRepository
                .findByDepositAccountIdOrderByCreatedAtDesc(account.getId(), pageable);

        Set<Long> personIds = historyPage.stream().map(DepositEmpService::personId).collect(Collectors.toSet());
        Map<Long, User> people = userRepository.findAllByIdIn(personIds).stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));

        Page<DepositEmpDto.HistoryItem> itemPage = historyPage.map(h ->
                DepositEmpDto.HistoryItem.builder()
                        .id(h.getId())
                        .type(h.getType())
                        .amount(h.getAmount())
                        .description(h.getDescription())
                        .requester(requesterLabel(h, people.get(personId(h))))
                        .createdAt(h.getCreatedAt())
                        .build()
        );

        return DepositEmpDto.HistoryResponse.builder()
                .currentBalance(account.getBalance())
                .histories(itemPage)
                .build();
    }

    /** 요청한 사람이 있으면 그 사람, 없으면(본사가 한 환불·지급) 처리한 사람 */
    private static Long personId(DepositHistory h) {
        return h.getRequestedBy() != null ? h.getRequestedBy() : h.getProcessedBy();
    }

    private static String requesterLabel(DepositHistory h, User person) {
        return titleOf(h, person) + "(" + UserDisplayNames.displayName(person) + ")";
    }

    private static String titleOf(DepositHistory h, User person) {
        if (h.getRequestedBy() == null && h.getType() != TransactionType.PAYMENT) return "본사 관리자";
        boolean owner = person != null && person.getUserRoles().stream()
                .anyMatch(ur -> "ROLE_OWNER".equals(ur.getRole().getRoleName()));
        return owner ? "점주" : "직원";
    }
}
