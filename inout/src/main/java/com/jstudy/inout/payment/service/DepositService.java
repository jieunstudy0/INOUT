package com.jstudy.inout.payment.service;

import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.payment.dto.DepositDto;
import com.jstudy.inout.payment.entity.*;
import com.jstudy.inout.payment.repository.*;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DepositService {

    private final DepositAccountRepository accountRepository;
    private final DepositHistoryRepository historyRepository;
    private final UserRepository userRepository;
    private final EntityManager entityManager;


    /** 본사가 신청 없이 직접 지급한다 (요청한 사람 없음) */
    @Transactional
    public DepositDto.Response chargeDeposit(Long targetUserId, Long processedBy, DepositDto.ChargeRequest request) {
        return chargeDeposit(targetUserId, processedBy, null, request);
    }

    /** requestedBy: 충전을 요청한 직원·점주. 거래 내역의 [요청자]에 보인다 */
    @Transactional
    public DepositDto.Response chargeDeposit(Long targetUserId, Long processedBy, Long requestedBy, DepositDto.ChargeRequest request) {
        validateAmount(request.getAmount());
        User targetUser = getUser(targetUserId);
        DepositAccount account = getOrCreateAccountForUpdate(targetUser);

        account.addBalance(request.getAmount());

        saveHistory(account, TransactionType.CHARGE, request.getAmount(), request.getDescription(), processedBy, requestedBy);

        return DepositDto.Response.builder()
                .userId(targetUserId)
                .currentBalance(account.getBalance())
                .message("충전이 완료되었습니다.")
                .build();
    }

    /**
     * 정해 둔 매장에 충전한다. 카드 결제·충전 신청은 결제·신청한 때의 매장으로 넣어야 한다 —
     * 그 사이 점주의 소속이 바뀌어도 돈을 낸 매장에 들어가게 (점주의 "지금 매장"으로 넣지 않는다).
     */
    @Transactional
    public DepositDto.Response chargeStore(Store store, Long ownerId, Long processedBy, Long requestedBy, long amount, String description) {
        validateAmount(amount);
        User owner = getUser(ownerId);
        DepositAccount account = getOrCreateAccountForUpdate(store, owner);
        account.addBalance(amount);
        saveHistory(account, TransactionType.CHARGE, amount, description, processedBy, requestedBy);
        return DepositDto.Response.builder()
                .userId(ownerId)
                .currentBalance(account.getBalance())
                .message("충전이 완료되었습니다.")
                .build();
    }


    @Transactional
    public DepositDto.Response refundDeposit(Long targetUserId, Long processedBy, DepositDto.RefundRequest request) {
        return refundDeposit(targetUserId, processedBy, request, null);
    }

    /** orderId: 이 환불이 생긴 발주. 거래 상세에서 그 발주와 같은 발주의 다른 거래를 찾는 데 쓴다 */
    @Transactional
    public DepositDto.Response refundDeposit(Long targetUserId, Long processedBy, DepositDto.RefundRequest request, Long orderId) {
        validateAmount(request.getAmount());
        User targetUser = getUser(targetUserId);
        DepositAccount account = getOrCreateAccountForUpdate(targetUser);

        account.addBalance(request.getAmount());
        saveHistory(account, TransactionType.REFUND, request.getAmount(), request.getDescription(), processedBy, null, orderId);

        return DepositDto.Response.builder()
                .userId(targetUserId)
                .currentBalance(account.getBalance())
                .message("환불 처리가 완료되었습니다.")
                .build();
    }

    private User getUser(Long userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> new InoutException(ErrorCode.USER_NOT_FOUND));
    }

    private DepositAccount getOrCreateAccountForUpdate(User user) {
        if (user.getStore() == null) {
            throw new InoutException(ErrorCode.STORE_REQUIRED, "소속 매장이 없는 사용자는 예치금을 사용할 수 없습니다.");
        }
        return getOrCreateAccountForUpdate(user.getStore(), user);
    }

    private DepositAccount getOrCreateAccountForUpdate(Store store, User owner) {
        return lockAccountOfStore(store.getId())
                .orElseGet(() -> accountRepository.save(DepositAccount.builder()
                        .user(owner)
                        .store(store)
                        .balance(0L)
                        .build()));
    }

    /**
     * 매장 예치금 계좌를 잠근다. 조건(매장 번호)으로 찾으면서 잠그지 않고, 먼저 읽은 계좌를 기본 키로 잠그며 최신 값을 다시 읽는다
     * (MySQL에서 조건 잠금이 동시 처리 때 거절·교착을 일으키던 문제 — TROUBLESHOOTING 2.6, 잠근 뒤 1차 캐시의 예전 값 — 2.2).
     */
    private java.util.Optional<DepositAccount> lockAccountOfStore(Long storeId) {
        java.util.Optional<DepositAccount> found = accountRepository.findByStoreId(storeId);
        found.ifPresent(a -> entityManager.refresh(a, LockModeType.PESSIMISTIC_WRITE));
        return found;
    }


    private DepositHistory saveHistory(DepositAccount account, TransactionType type,
            Long amount, String desc, Long processedBy, Long requestedBy) {
        return saveHistory(account, type, amount, desc, processedBy, requestedBy, null);
    }

    private DepositHistory saveHistory(DepositAccount account, TransactionType type,
            Long amount, String desc, Long processedBy, Long requestedBy, Long orderId) {
        DepositHistory history = DepositHistory.builder()
                .depositAccount(account)
                .type(type)
                .amount(amount)
                .description(desc)
                .processedBy(processedBy)
                .requestedBy(requestedBy)
                .relatedOrderId(orderId)
                .balanceAfter(account.getBalance())
                .build();
        return historyRepository.save(history);
    }

    private void validateAmount(Long amount) {
        if (amount == null || amount <= 0) {
            throw new InoutException(ErrorCode.INVALID_AMOUNT);
        }
    }
    
    @Transactional
    public void deductDeposit(Long targetUserId, Long adminId, long amount, String description) {
        deductDeposit(targetUserId, adminId, amount, description, null);
    }

    @Transactional
    public void deductDeposit(Long targetUserId, Long adminId, long amount, String description, Long orderId) {
        deduct(targetUserId, adminId, amount, description, orderId, TransactionType.PAYMENT);
    }

    /**
     * 카드 충전 취소: 카드 결제를 취소하기 전에 예치금에서 먼저 뺀다. 잔액이 모자라면 INSUFFICIENT_BALANCE.
     * ownerId는 취소를 요청한 점주(거래 내역의 요청자), adminId는 승인한 본사 관리자다.
     */
    @Transactional
    public DepositHistory deductForCardCancel(Store store, Long ownerId, Long adminId, long amount, String description) {
        validateAmount(amount);
        DepositAccount account = lockAccountOfStore(store.getId())
                .orElseThrow(() -> new InoutException(ErrorCode.ACCOUNT_NOT_FOUND));
        return deductFrom(account, ownerId, adminId, amount, description, null, TransactionType.CARD_CANCEL);
    }

    /**
     * 카드 충전 취소를 결제사가 거절해, 먼저 뺀 예치금을 되돌린다.
     * 종류를 충전(CHARGE)과 나눈다 — 새로 들어온 돈이 아니라서 "이번 달 충전"에 더하면 안 된다.
     */
    @Transactional
    public DepositHistory restoreCardCancel(Store store, Long ownerId, Long adminId, long amount, String description) {
        validateAmount(amount);
        DepositAccount account = getOrCreateAccountForUpdate(store, getUser(ownerId));
        account.addBalance(amount);
        return saveHistory(account, TransactionType.CARD_CANCEL_REVERT, amount, description, adminId, ownerId);
    }

    private DepositHistory deduct(Long targetUserId, Long adminId, long amount, String description, Long orderId, TransactionType type) {
        User targetUser = getUser(targetUserId);
        if (targetUser.getStore() == null) {
            throw new InoutException(ErrorCode.STORE_REQUIRED, "소속 매장이 없는 사용자는 예치금을 사용할 수 없습니다.");
        }

        DepositAccount account = lockAccountOfStore(targetUser.getStore().getId())
                .orElseThrow(() -> new InoutException(ErrorCode.ACCOUNT_NOT_FOUND));
        return deductFrom(account, targetUserId, adminId, amount, description, orderId, type);
    }

    private DepositHistory deductFrom(DepositAccount account, Long targetUserId, Long adminId, long amount,
            String description, Long orderId, TransactionType type) {
        try {
            account.deductBalance(amount);
        } catch (IllegalStateException e) {
            throw new InoutException(ErrorCode.INSUFFICIENT_BALANCE);
        }

        DepositHistory history = DepositHistory.builder()
                .depositAccount(account)
                .type(type)
                .amount(amount)
                .description(description)
                .relatedOrderId(orderId)
                .processedBy(adminId)
                .requestedBy(targetUserId)
                .balanceAfter(account.getBalance())
                .build();
        return historyRepository.save(history);
    }

}