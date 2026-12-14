package com.jstudy.inout.contract.service;

import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.contract.dto.ContractDtos;
import com.jstudy.inout.contract.dto.ContractTerms;
import com.jstudy.inout.contract.dto.PayAccount;
import com.jstudy.inout.contract.entity.ContractAction;
import com.jstudy.inout.contract.entity.ContractRole;
import com.jstudy.inout.contract.entity.ContractStatus;
import com.jstudy.inout.contract.entity.WageType;
import com.jstudy.inout.contract.entity.WorkContract;
import com.jstudy.inout.contract.entity.WorkContractLog;
import com.jstudy.inout.contract.repository.WorkContractLogRepository;
import com.jstudy.inout.contract.repository.WorkContractRepository;
import com.jstudy.inout.notification.entity.NotificationType;
import com.jstudy.inout.notification.service.NotificationEvent.Target;
import com.jstudy.inout.notification.service.Notifier;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 근로계약서: 직원이 쓰고 → 점주가 확인해 서명한다. 점주와 본사는 내용을 고칠 수 있지만 고치면 서명이 풀려 직원 확인부터 다시 한다.
 * 체결된 계약서를 고치면 원본은 두고 변경 계약을 새로 만든다. 본사는 당사자가 아니라 서명하거나 취소할 수 없다.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class WorkContractService {

    private final WorkContractRepository contractRepository;
    private final WorkContractLogRepository logRepository;
    private final UserRepository userRepository;
    private final Notifier notifier;

    /** 요청한 사람. storeId는 점주만 쓴다 (로그인한 사람의 매장) */
    public record Actor(ContractRole role, Long userId, Long storeId) {

        public static Actor worker(Long userId) {
            return new Actor(ContractRole.WORKER, userId, null);
        }

        public static Actor owner(Long userId, Long storeId) {
            return new Actor(ContractRole.OWNER, userId, storeId);
        }

        public static Actor hq(Long userId) {
            return new Actor(ContractRole.HQ, userId, null);
        }
    }

    /** 본사 목록의 거르기 조건. 점주·직원은 자기 범위로 고정된다 */
    public record Filter(Long workerId, Long storeId, Collection<ContractStatus> statuses, String keyword) {
    }

    public Page<ContractDtos.Row> getList(Actor actor, Filter f, Pageable pageable) {
        Collection<ContractStatus> statuses = f.statuses() == null || f.statuses().isEmpty() ? EnumSet.allOf(ContractStatus.class) : f.statuses();
        String keyword = f.keyword() == null || f.keyword().isBlank() ? null : f.keyword().trim();
        return switch (actor.role()) {
            case WORKER -> contractRepository.search(actor.userId(), null, statuses, actor.userId(), null, pageable);
            case OWNER -> contractRepository.search(f.workerId(), actor.storeId(), statuses, null, keyword, pageable);
            case HQ -> contractRepository.search(f.workerId(), f.storeId(), statuses, null, keyword, pageable);
        };
    }

    public ContractDtos.Detail getDetail(Actor actor, Long id) {
        WorkContract c = contractRepository.findById(id).orElseThrow(() -> new InoutException(ErrorCode.CONTRACT_NOT_FOUND));
        requireAccess(actor, c);
        return toDetail(actor, c);
    }

    /** 직원이 새로 쓰기 시작한다. 이 매장에서 체결한 계약이 있으면 그 내용을 채워 변경 계약으로 시작한다 */
    @Transactional
    public ContractDtos.Detail create(Long workerId) {
        User worker = lockWorker(workerId);
        Store store = worker.getStore();
        if (store == null || store.isHeadquarters()) {
            throw new InoutException(ErrorCode.STORE_REQUIRED, "매장에 소속된 직원만 근로계약서를 쓸 수 있습니다.");
        }
        requireNothingOpen(workerId);
        WorkContract previous = contractRepository
                .findFirstByWorker_IdAndStore_IdAndStatusOrderByIdDesc(workerId, store.getId(), ContractStatus.SIGNED).orElse(null);
        WorkContract saved = contractRepository.save(WorkContract.draft(worker, previous == null ? defaults(worker) : previous.terms(), previous));
        return toDetail(Actor.worker(workerId), saved);
    }

    private static ContractTerms defaults(User worker) {
        Store store = worker.getStore();
        return new ContractTerms(null, null, store.getName() + " (" + store.getAddress() + ")", null, null, List.of(), null,
                WageType.HOURLY, null, null, null, null, new PayAccount(null, worker.getName(), null), true, true, true, true, null);
    }

    /** 내용을 고친다. 체결된 계약서면 변경 계약을 새로 만들어 돌려준다 (돌려주는 id가 달라진다) */
    @Transactional
    public ContractDtos.Detail edit(Actor actor, Long id, ContractDtos.EditRequest request) {
        WorkContract c = lockFor(actor, id);
        requireSameRevision(c, request.revision());
        // 임금 계좌는 직원만 바꾼다. 점주·본사가 보낸 계좌는 쓰지 않고 지금 계좌를 둔다
        ContractTerms terms = actor.role() == ContractRole.WORKER ? request.terms() : request.terms().withPayAccount(c.terms().payAccount());
        if (c.getStatus() == ContractStatus.DRAFT) {
            c.edit(terms);
            return toDetail(actor, saveNow(c));
        }
        if (c.getStatus() != ContractStatus.SIGNED && !c.getStatus().isWaiting()) {
            throw new InoutException(ErrorCode.INVALID_CONTRACT_STATUS, "지난 계약서나 취소된 계약서는 고칠 수 없습니다.");
        }
        String reason = requireReason(request.reason(), "고치는 이유를 입력해 주세요.");
        // 계좌가 빈 예전 계약서도 점주·본사가 다른 내용은 고칠 수 있다. 계좌는 직원이 서명하기 전에 적는다
        requireNoProblems(terms, c.getWorkerBirthday(), actor.role() == ContractRole.WORKER);
        List<String> changes = ContractText.changes(c.terms(), terms);
        if (changes.isEmpty()) {
            throw new InoutException(ErrorCode.CONTRACT_NOT_CHANGED);
        }
        User editor = loadUser(actor.userId());
        boolean revising = c.getStatus() == ContractStatus.SIGNED;
        WorkContract target;
        if (revising) {
            lockWorker(c.getWorker().getId());
            requireNothingOpen(c.getWorker().getId());
            target = contractRepository.save(WorkContract.revisionOf(c, terms));
        } else {
            c.edit(terms);
            target = saveNow(c);
        }
        log(target, editor, actor.role(), revising ? ContractAction.REVISED : ContractAction.EDITED, reason, changes);
        String what = revising ? "변경 계약을 만들었습니다" : "근로계약서를 고쳤습니다";
        notifyOthers(target, actor, NotificationType.CONTRACT_TODO, roleName(actor.role()) + " " + editor.getName() + " 님이 " + target.getWorkerName() + " 님의 " + what,
                "바뀐 내용을 확인하고 서명해 주세요.");
        return toDetail(actor, target);
    }

    /** 직원이나 점주가 서명한다. 화면이 보던 내용(revision)과 지금 내용이 다르면 거절한다 */
    @Transactional
    public ContractDtos.Detail sign(Actor actor, Long id, ContractDtos.SignRequest request) {
        requireParty(actor);
        WorkContract c = lockFor(actor, id);
        requireSameRevision(c, request.revision());
        if (!request.agreed()) {
            throw new InoutException(ErrorCode.CONTRACT_AGREE_REQUIRED);
        }
        String signature = SignatureImage.require(request.signature());
        requireNoProblems(c.terms(), c.getWorkerBirthday(), true);
        User signer = loadUser(actor.userId());
        LocalDateTime now = LocalDateTime.now();
        if (actor.role() == ContractRole.WORKER) {
            c.signByWorker(signature, now);
        } else {
            if (signer.getId().equals(c.getWorker().getId())) {
                throw new InoutException(ErrorCode.INVALID_CONTRACT_STATUS, "자기 계약서에 점주로 서명할 수 없습니다.");
            }
            c.signByOwner(signer, signature, now);
        }
        log(c, signer, actor.role(), ContractAction.SIGNED, null, List.of());
        if (c.getStatus() == ContractStatus.SIGNED) {
            log(c, signer, actor.role(), ContractAction.COMPLETED, null, List.of());
            notifyOthers(c, actor, NotificationType.CONTRACT_RESULT, c.getWorkerName() + " 님의 근로계약이 체결되었습니다", "계약서는 언제든 다시 보고 인쇄할 수 있습니다.");
        } else {
            notifyOthers(c, actor, NotificationType.CONTRACT_TODO, signer.getName() + " 님이 근로계약서에 서명했습니다", "내용을 확인하고 서명해 주세요.");
        }
        return toDetail(actor, c);
    }

    @Transactional
    public ContractDtos.Detail cancel(Actor actor, Long id, String rawReason) {
        requireParty(actor);
        WorkContract c = lockFor(actor, id);
        boolean draft = c.getStatus() == ContractStatus.DRAFT;
        String reason = draft ? null : requireReason(rawReason, "취소하는 이유를 입력해 주세요.");
        c.cancel();
        User user = loadUser(actor.userId());
        log(c, user, actor.role(), ContractAction.CANCELLED, reason, List.of());
        if (!draft) {
            notifyOthers(c, actor, NotificationType.CONTRACT_RESULT, user.getName() + " 님이 " + c.getWorkerName() + " 님의 근로계약서를 취소했습니다", "이유: " + reason);
        }
        return toDetail(actor, c);
    }

    public List<ContractDtos.MissingWorker> getWorkersWithoutContract(Long storeId) {
        return missing(storeId).stream().map(u -> new ContractDtos.MissingWorker(u.getId(), u.getName(), u.getPhone())).toList();
    }

    /** 점주가 아직 쓰지 않은 직원에게 작성해 달라고 알린다 */
    @Transactional
    public void requestWriting(Long ownerId, Long storeId, Long workerId) {
        if (missing(storeId).stream().noneMatch(u -> u.getId().equals(workerId))) {
            throw new InoutException(ErrorCode.INVALID_CONTRACT_STATUS, "우리 매장 직원이 아니거나 이미 계약서를 쓴 직원입니다.");
        }
        notifier.send(NotificationType.CONTRACT_TODO, "점주님이 근로계약서 작성을 요청했습니다", "내 근무 › 근로계약서에서 작성해 주세요.", ownerId,
                Target.user(workerId, "/emp/contracts"));
    }

    private List<User> missing(Long storeId) {
        return contractRepository.findWorkersWithoutContract(storeId,
                EnumSet.of(ContractStatus.WAITING_WORKER, ContractStatus.WAITING_OWNER, ContractStatus.SIGNED));
    }

    // ── 검사 ─────────────────────────────────────────────

    private WorkContract lockFor(Actor actor, Long id) {
        WorkContract c = contractRepository.findByIdForUpdate(id).orElseThrow(() -> new InoutException(ErrorCode.CONTRACT_NOT_FOUND));
        requireAccess(actor, c);
        return c;
    }

    /** 직원은 자기 것, 점주는 자기 매장 것, 본사는 모두. 보내기 전의 계약서는 쓰는 직원만 본다 */
    private static void requireAccess(Actor actor, WorkContract c) {
        if (actor.role() == ContractRole.WORKER) {
            if (!c.getWorker().getId().equals(actor.userId())) {
                throw new InoutException(ErrorCode.NOT_OWNER, "본인의 근로계약서만 볼 수 있습니다.");
            }
            return;
        }
        if (actor.role() == ContractRole.OWNER && !c.getStore().getId().equals(actor.storeId())) {
            throw new InoutException(ErrorCode.CROSS_STORE_FORBIDDEN, "소속 매장의 근로계약서만 볼 수 있습니다.");
        }
        if (!c.isSent()) {
            throw new InoutException(ErrorCode.CONTRACT_NOT_FOUND);
        }
    }

    private static void requireParty(Actor actor) {
        if (actor.role() == ContractRole.HQ) {
            throw new InoutException(ErrorCode.INVALID_CONTRACT_STATUS, "서명과 취소는 계약 당사자인 직원과 점주만 할 수 있습니다.");
        }
    }

    private static void requireSameRevision(WorkContract c, int seen) {
        if (c.getRevision() != seen) {
            throw new InoutException(ErrorCode.CONTRACT_REVISION_CHANGED);
        }
    }

    private static void requireNoProblems(ContractTerms terms, LocalDate birthday, boolean withAccount) {
        List<ContractRules.Problem> problems = ContractRules.problems(terms, birthday).stream()
                .filter(p -> withAccount || !p.field().equals(ContractRules.PAY_ACCOUNT)).toList();
        if (!problems.isEmpty()) {
            throw new InoutException(ErrorCode.INVALID_CONTRACT_TERMS, problems.get(0).message());
        }
    }

    private static String requireReason(String reason, String message) {
        if (reason == null || reason.isBlank()) {
            throw new InoutException(ErrorCode.CONTRACT_REASON_REQUIRED, message);
        }
        return reason.trim();
    }

    /** 같은 직원의 계약서를 두 곳에서 동시에 새로 만들지 못하게 직원 행을 잠근다 */
    private User lockWorker(Long workerId) {
        return userRepository.findByIdForUpdate(workerId).orElseThrow(() -> new InoutException(ErrorCode.USER_NOT_FOUND));
    }

    private void requireNothingOpen(Long workerId) {
        if (contractRepository.existsByWorker_IdAndStatusIn(workerId, ContractStatus.OPEN)) {
            throw new InoutException(ErrorCode.CONTRACT_IN_PROGRESS);
        }
    }

    private User loadUser(Long id) {
        return userRepository.findById(id).orElseThrow(() -> new InoutException(ErrorCode.USER_NOT_FOUND));
    }

    // ── 기록·알림·변환 ───────────────────────────────────

    private WorkContract saveNow(WorkContract c) {
        return contractRepository.saveAndFlush(c);
    }

    private void log(WorkContract c, User actor, ContractRole role, ContractAction action, String reason, List<String> changes) {
        logRepository.save(new WorkContractLog(c, actor, role, action, reason, changes, LocalDateTime.now()));
    }

    /** 이 일을 한 사람을 뺀 당사자에게 (본사가 고쳤으면 두 사람 모두에게) */
    private void notifyOthers(WorkContract c, Actor actor, NotificationType type, String title, String message) {
        List<Target> targets = new ArrayList<>();
        if (actor.role() != ContractRole.WORKER) {
            targets.add(Target.user(c.getWorker().getId(), "/emp/contracts/" + c.getId()));
        }
        if (actor.role() != ContractRole.OWNER) {
            targets.add(Target.storeOwners(c.getStore().getId(), "/owner/contracts/" + c.getId()));
        }
        notifier.send(type, title, message, actor.userId(), targets.toArray(Target[]::new));
    }

    private static String roleName(ContractRole role) {
        return switch (role) {
            case WORKER -> "직원";
            case OWNER -> "점주";
            case HQ -> "본사";
        };
    }

    private ContractDtos.Detail toDetail(Actor actor, WorkContract c) {
        ContractTerms terms = c.terms();
        boolean open = ContractStatus.OPEN.contains(c.getStatus());
        boolean party = actor.role() != ContractRole.HQ;
        boolean signedByMe = actor.role() == ContractRole.WORKER ? c.getWorkerSignedAt() != null : c.getOwnerSignedAt() != null;
        List<ContractRules.Problem> problems = open ? ContractRules.problems(terms, c.getWorkerBirthday()) : List.of();
        boolean canRevise = c.getStatus() == ContractStatus.SIGNED
                && !contractRepository.existsByWorker_IdAndStatusIn(c.getWorker().getId(), ContractStatus.OPEN);
        return new ContractDtos.Detail(c.getId(), c.getStatus(), c.getRevision(), c.getPrevious() == null ? null : c.getPrevious().getId(),
                c.getStoreName(), c.getStoreAddress(), c.getStorePhone(),
                c.getWorker().getId(), c.getWorkerName(), c.getWorkerPhone(), c.getWorkerBirthday(),
                terms, terms.weeklyMinutes(), ContractRules.minimumWage(terms.startDate() == null ? LocalDate.now() : terms.startDate()),
                c.getWorkerSignedAt() == null ? null : new ContractDtos.Sign(c.getWorkerName(), c.getWorkerSignature(), c.getWorkerSignedAt()),
                c.getOwnerSignedAt() == null ? null : new ContractDtos.Sign(c.getOwnerName(), c.getOwnerSignature(), c.getOwnerSignedAt()),
                c.getCreatedAt(), c.getCompletedAt(), problems, open ? ContractRules.warnings(terms, c.getWorkerBirthday(), c.getWorkerName()) : List.of(),
                logRepository.findAllByContract_IdOrderByIdAsc(c.getId()).stream()
                        .map(l -> new ContractDtos.Log(l.getActorName(), l.getActorRole(), l.getAction(), l.getReason(), l.changeLines(), l.getCreatedAt())).toList(),
                open || canRevise, open && party && !signedByMe, open && party);
    }
}
