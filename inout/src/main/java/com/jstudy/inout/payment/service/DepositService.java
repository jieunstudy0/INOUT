package com.jstudy.inout.payment.service;

import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.order.entity.OrderRequest;
import com.jstudy.inout.order.entity.OrderStatus;
import com.jstudy.inout.payment.dto.DepositDto;
import com.jstudy.inout.payment.entity.*;
import com.jstudy.inout.payment.repository.*;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DepositService {

    private final DepositAccountRepository accountRepository;
    private final DepositHistoryRepository historyRepository;
    private final UserRepository userRepository;
    private final EntityManager entityManager;


    /*
     * 거래를 남기는 메서드는 모두 원래 건(DepositSource)을 필수로 받는다. 상세 화면은 설명 글이 아니라 이 값으로 원래 건을 찾는다.
     * 본사가 신청 없이 직접 지급·환불한 것도 DepositSource.manual()로 분명히 적는다.
     */

    /** requestedBy: 충전을 요청한 직원·점주. 거래 내역의 [요청자]에 보인다 (본사 직접 지급은 null) */
    @Transactional
    public DepositDto.Response chargeDeposit(Long targetUserId, Long processedBy, Long requestedBy,
            DepositDto.ChargeRequest request, DepositSource source) {
        validateAmount(request.getAmount());
        User targetUser = getUser(targetUserId);
        DepositAccount account = getOrCreateAccountForUpdate(targetUser);

        account.addBalance(request.getAmount());

        saveHistory(account, TransactionType.CHARGE, request.getAmount(), request.getDescription(), processedBy, requestedBy, source);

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
    public DepositDto.Response chargeStore(Store store, Long ownerId, Long processedBy, Long requestedBy, long amount,
            String description, DepositSource source) {
        validateAmount(amount);
        User owner = getUser(ownerId);
        DepositAccount account = getOrCreateAccountForUpdate(store, owner);
        account.addBalance(amount);
        saveHistory(account, TransactionType.CHARGE, amount, description, processedBy, requestedBy, source);
        return DepositDto.Response.builder()
                .userId(ownerId)
                .currentBalance(account.getBalance())
                .message("충전이 완료되었습니다.")
                .build();
    }


    @Transactional
    public DepositDto.Response refundDeposit(Long targetUserId, Long processedBy, DepositDto.RefundRequest request, DepositSource source) {
        validateAmount(request.getAmount());
        User targetUser = getUser(targetUserId);
        DepositAccount account = getOrCreateAccountForUpdate(targetUser);

        account.addBalance(request.getAmount());
        saveHistory(account, TransactionType.REFUND, request.getAmount(), request.getDescription(), processedBy, null, source);

        return DepositDto.Response.builder()
                .userId(targetUserId)
                .currentBalance(account.getBalance())
                .message("환불 처리가 완료되었습니다.")
                .build();
    }

    /** 점주가 반려한 기안인가. 점주는 결제하기 전에만, 본사는 결제한 뒤에만 반려하므로 결제 내역이 있는지로 가른다 */
    @Transactional(readOnly = true)
    public boolean isRejectedByOwner(OrderRequest order) {
        return order.getStatus() == OrderStatus.REJECTED
                && !historyRepository.existsByRelatedOrderIdAndType(order.getId(), TransactionType.PAYMENT);
    }

    /**
     * 결제하는 사람의 1일 한도를 검사하고 오늘 사용액에 더한다.
     * 잠그기 전에 이미 읽은 사용자라 잠금 조회만으로는 예전 사용액이 남는다. refresh로 잠그면서 최신 값을 다시 읽는다
     * (결제 두 건이 겹치면 한도를 넘겨 결제되던 문제 — TROUBLESHOOTING 2.9).
     */
    @Transactional
    public void consumeDailyLimit(Long payerId, long amount) {
        User payer = getUser(payerId);
        entityManager.refresh(payer, LockModeType.PESSIMISTIC_WRITE);
        try {
            payer.consumeDailyDeposit(amount, LocalDate.now());
        } catch (IllegalStateException e) {
            throw new InoutException(ErrorCode.DAILY_DEPOSIT_LIMIT_EXCEEDED);
        }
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
            Long amount, String desc, Long processedBy, Long requestedBy, DepositSource source) {
        java.util.Objects.requireNonNull(source, "예치금 거래의 원래 건이 필요합니다");
        DepositHistory history = DepositHistory.builder()
                .depositAccount(account)
                .type(type)
                .amount(amount)
                .description(desc)
                .processedBy(processedBy)
                .requestedBy(requestedBy)
                .source(source)
                .balanceAfter(account.getBalance())
                .build();
        return saveAndLog(history);
    }

    /** 예치금이 바뀌는 길은 모두 여기를 지난다. 설명 글(사람이 쓴 사유가 들어갈 수 있음)은 로그에 남기지 않는다 */
    private DepositHistory saveAndLog(DepositHistory history) {
        DepositHistory saved = historyRepository.save(history);
        DepositAccount account = saved.getDepositAccount();
        log.info("[예치금] {} {}원: storeId={}, 잔액={}, 원래 건={}:{}, 처리={}, historyId={}",
                saved.getType(), saved.getAmount(),
                account.getStore() != null ? account.getStore().getId() : null, saved.getBalanceAfter(),
                saved.getSourceType(), saved.getSourceId(), saved.getProcessedBy(), saved.getId());
        return saved;
    }

    private void validateAmount(Long amount) {
        if (amount == null || amount <= 0) {
            throw new InoutException(ErrorCode.INVALID_AMOUNT);
        }
    }
    
    @Transactional
    public void deductDeposit(Long targetUserId, Long adminId, long amount, String description, DepositSource source) {
        deduct(targetUserId, adminId, amount, description, source, TransactionType.PAYMENT);
    }

    /**
     * 카드 충전 취소: 카드 결제를 취소하기 전에 예치금에서 먼저 뺀다. 잔액이 모자라면 INSUFFICIENT_BALANCE.
     * ownerId는 취소를 요청한 점주(거래 내역의 요청자), adminId는 승인한 본사 관리자다.
     */
    @Transactional
    public DepositHistory deductForCardCancel(Store store, Long ownerId, Long adminId, long amount, String description, Long cancelId) {
        validateAmount(amount);
        DepositAccount account = lockAccountOfStore(store.getId())
                .orElseThrow(() -> new InoutException(ErrorCode.ACCOUNT_NOT_FOUND));
        return deductFrom(account, ownerId, adminId, amount, description, DepositSource.cardCancel(cancelId), TransactionType.CARD_CANCEL);
    }

    /**
     * 카드 충전 취소를 결제사가 거절해, 먼저 뺀 예치금을 되돌린다.
     * 종류를 충전(CHARGE)과 나눈다 — 새로 들어온 돈이 아니라서 "이번 달 충전"에 더하면 안 된다.
     */
    @Transactional
    public DepositHistory restoreCardCancel(Store store, Long ownerId, Long adminId, long amount, String description, Long cancelId) {
        validateAmount(amount);
        DepositAccount account = getOrCreateAccountForUpdate(store, getUser(ownerId));
        account.addBalance(amount);
        return saveHistory(account, TransactionType.CARD_CANCEL_REVERT, amount, description, adminId, ownerId, DepositSource.cardCancel(cancelId));
    }

    private DepositHistory deduct(Long targetUserId, Long adminId, long amount, String description, DepositSource source, TransactionType type) {
        User targetUser = getUser(targetUserId);
        if (targetUser.getStore() == null) {
            throw new InoutException(ErrorCode.STORE_REQUIRED, "소속 매장이 없는 사용자는 예치금을 사용할 수 없습니다.");
        }

        DepositAccount account = lockAccountOfStore(targetUser.getStore().getId())
                .orElseThrow(() -> new InoutException(ErrorCode.ACCOUNT_NOT_FOUND));
        return deductFrom(account, targetUserId, adminId, amount, description, source, type);
    }

    private DepositHistory deductFrom(DepositAccount account, Long targetUserId, Long adminId, long amount,
            String description, DepositSource source, TransactionType type) {
        java.util.Objects.requireNonNull(source, "예치금 거래의 원래 건이 필요합니다");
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
                .source(source)
                .processedBy(adminId)
                .requestedBy(targetUserId)
                .balanceAfter(account.getBalance())
                .build();
        return saveAndLog(history);
    }

}