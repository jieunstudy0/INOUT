# INOUT 트러블슈팅 & 기술 고도화 회고록

> **문서 성격**  
> INOUT을 만들며 고친 문제를 단순 수정은 빼고 모은 전체 기록입니다. 자세한 근거가 필요할 때 찾아보는 용도입니다.  
> **먼저 읽을 대표 사례 8가지는 [`TROUBLESHOOTING_TOP.md`](TROUBLESHOOTING_TOP.md)에 있습니다.**  
> 대상 모듈: Spring Boot 3.5.7 / Spring 6.2 / JPA(Hibernate 6) / MySQL 8 / JUnit5 + Mockito / React 19 + Vite

---

# SECTION 1. 성능 최적화 및 DB 접근 효율화

> 기능이 동작한다는 것과 **수십 명이 동시에 요청을 보냈을 때도 안정적으로 동작하는가**는 다른 차원의 문제다.

---

## 1.1 `OrderEmpService` — 발주 요청 시점의 Fail-Fast 재고 검증 및 N+1 차단

### 📌 문제 현상 (Issue)
기존 발주 기안(`submitOrderRequest`)은 재고 검증 없이 `OrderRequest` / `OrderDetail`을 즉시 INSERT했다. 직원 여러 명이 동일 상품을 동시 주문할 경우, 모두 `REQUESTED` 상태로 DB에 INSERT된 뒤 결제/승인 단계에서 뒤늦게 실패했다. 불필요한 DB INSERT 발생, 결제 락 경합, 사용자에게 늦은 실패 응답을 주는 문제가 존재했다. 또한 다른 사용자의 `cartDetailId`를 넘길 경우 타인의 장바구니 상품이 주문되는 소유권 검증 누락이 존재했다.

### 🔍 원인 분석 (Cause)
- **검증 시점의 지연**: DB 저장 이후 결제·승인 단계에서 비로소 재고를 확인하는 구조적 한계
- **소유권 검증 누락**: `findAllById` 사용 시 단순 ID 존재 여부만 조회하여 작성자와의 관계 미검증
- **N+1 문제**: `cartDetail.getCart().getUser().getId()` 접근 시 LAZY 프록시 로딩으로 인한 추가 쿼리 발생

### 🛠️ 해결 방법 (Solution)
1. `findWithCartAndUserByIds` fetch join을 작성해 Cart와 User 데이터를 1회 쿼리로 일괄 조회(N+1 차단)
2. 타인의 `cartDetailId` 접근 시 `403 NOT_OWNER` 예외 즉시 발생
3. `findByIdWithLock`(비관적 쓰기 락)을 적용하여 사전 재고 검증을 수행하고, 부족 시 DB INSERT 없이 즉시 `400` 응답

```java
// OrderEmpService.java - 발주 요청 전 사전 검증 로직
List<CartDetail> selectedItems = cartDetailRepository.findWithCartAndUserByIds(request.getCartDetailIds());

for (CartDetail cartItem : selectedItems) {
    if (!cartItem.getCart().getUser().getId().equals(userId)) {
        throw new InoutException(ErrorCode.NOT_OWNER, "본인의 장바구니 상품만 발주할 수 있습니다.");
    }
    Item item = itemRepository.findByIdWithLock(cartItem.getItem().getItemId())
            .orElseThrow(() -> new InoutException(ErrorCode.ITEM_NOT_FOUND));

    if (item.getCurrentStock() < cartItem.getQuantity()) {
        throw new InoutException(ErrorCode.STOCK_SHORTAGE, item.getName() + " 재고가 부족합니다.");
    }
}

```

### 💡 성과 및 깨달음 (Insight)

* 재고 부족 시 **`OrderRequest`/`OrderDetail` 테이블에 단 1건의 무효 데이터도 INSERT되지 않도록 개선**
* 발주는 본질적으로 "재고를 점유하겠다"는 요청이므로, **CUD 작업 수행 이전에 가능 여부를 먼저 결정(Fail-Fast)해야 한다**는 원칙을 정립함

---

## 1.2 `StockAdmService` — 재고 이력 중복 조회(4회 → 2회) 개선

### 📌 문제 현상 (Issue)

재고 상세 페이지(`getStockDetail`)는 이력 목록(페이징)과 누적 집계(총 입고량/사용량)를 함께 반환해야 했다. 기존 구현은 페이징용 쿼리와 집계용 쿼리를 각각 실행하여, 한 번의 API 호출에 동일한 이력 테이블을 총 **4번 SELECT**하고 있었다.

### 🔍 원인 분석 (Cause)

페이징 처리와 통계 집계 로직이 분리되어 동일한 대상 데이터를 DB에서 두 번 끌어오는 조회 중복이 원인이었다. 데이터 양이 늘어날수록 DB I/O 병목이 선형적으로 증가하는 구조였다.

### 🛠️ 해결 방법 (Solution)

* DB 조회를 입고/출고 각 1회씩 **총 2회로 단축**
* 페이징은 `Java Stream skip/limit`을 활용해 메모리 슬라이싱 처리
* 통계 집계는 이미 조회한 **동일 메모리 리스트**에서 `mapToLong(...).sum()`으로 연산

```java
// StockAdmService.java - 쿼리 단축 및 메모리 집계
List<StockHistoryResponse> allHistory = getAllHistoryForStats(itemId); // DB SELECT 2회 수행

List<StockHistoryResponse> pagedHistory = allHistory.stream()
        .skip((long) page * size)
        .limit(size)
        .collect(Collectors.toList());

return StockDetailResponse.builder()
        .history(pagedHistory)
        .totalReceived(allHistory.stream()
                .filter(h -> h.getType().equals("입고"))
                .mapToLong(StockHistoryResponse::getQuantity).sum())
        .totalUsed(allHistory.stream()
                .filter(h -> h.getType().equals("사용"))
                .mapToLong(h -> Math.abs(h.getQuantity())).sum())
        .build();

```

### 💡 성과 및 깨달음 (Insight)

* 화면당 **DB SELECT 횟수를 4회에서 2회로 50% 단축**
* 정렬 로직을 단일 메서드로 집중시켜 페이징과 집계 데이터 간 정합성 확보

---

# SECTION 2. 분산 트랜잭션 및 정합성 제어 (★ 핵심 역량)

> 동시에 100명이 같은 상품을 구매하더라도 **단 한 줄의 재고 오차나 예치금 누수가 없어야 한다.**

---

## 2.1 `OrderApprovalTxService` 보상 트랜잭션의 데이터 불일치 — 2-Pass 검증 전략

### 📌 문제 현상 (Issue)

관리자 일괄 승인 작업(`REQUIRES_NEW` 분리) 중, 한 주문 내 품목 3개 중 마지막 3번 품목의 재고가 부족한 상황이 발생했을 때:
1번 품목 차감 ➔ 2번 품목 차감 ➔ 3번 품목에서 `NotEnoughStockException` 발생 ➔ `catch` 블록에서 전액 환불 및 `REJECTED` 처리 후 커밋되는 흐름으로 작동했다.
이로 인해 **1·2번 품목은 실제 DB 재고가 차감되었음에도 손님에게는 전액 환불 처리**되는 데이터 정합성 파손이 발생했다.

### 🔍 원인 분석 (Cause)

* **선차감 + 후검증 구조**: 루프 내에서 차감과 검증을 동시에 진행하여, 중간 예외 발생 시 이전 루프에서 이미 변경된 엔티티 상태가 영속성 컨텍스트(PC)에 잔존함
* **Catch 블록 내 커밋**: 예외 발생 시 `catch` 문에서 보상 트랜잭션(환불/상태변경)을 호출하여 진행함으로써, 이전 루프의 차감 내역과 환불 처리가 한꺼번에 DB에 flush/commit됨

### 🛠️ 해결 방법 (Solution)

검증 단계와 실행 단계를 완전히 격리하는 **2-Pass 전략**을 도입했다.

* **Pass 1 (검증)**: 비관적 락 획득 + `entityManager.refresh()` + 전체 품목의 재고 수량만 검증 (DB 변경 없음)
* **Pass 2 (실행)**: 모든 품목의 재고 검증이 통과된 경우에만 실제 차감, 이력 저장, 상태 변경 진행

```java
// OrderApprovalTxService.java - Pass 1 검증과 Pass 2 실행 분리
Map<Long, Item> lockedItems = new LinkedHashMap<>();

// Pass 1: 비관적 락 및 수량 사전 검증 (데이터 변경 없음)
for (OrderDetail detail : waitingDetails) {
    Long itemId = detail.getItem().getItemId();
    Item item = lockedItems.computeIfAbsent(itemId, id ->
            itemRepository.findByIdWithLock(id).orElseThrow(...));
            
    entityManager.refresh(item, LockModeType.PESSIMISTIC_WRITE); // Stale PC 방지
    if (item.getCurrentStock() < detail.getRequestQuantity()) {
        throw NotEnoughStockException.withCurrentStock(...);
    }
}

// Pass 2: 모든 검증 통과 시에만 실제 차감 수행
for (OrderDetail detail : waitingDetails) {
    lockedItems.get(detail.getItem().getItemId()).removeStock(detail.getRequestQuantity());
    // ... 이력 저장 및 상태 변경 ...
}

```

### 💡 성과 및 깨달음 (Insight)

* N개 품목 중 단 하나라도 재고가 부족할 경우 **어떤 품목도 차감되지 않은 상태에서 안전하게 REJECTED 및 환불 처리**가 이루어짐을 검증
* **검증과 실행은 반드시 분리되어야 한다.** 실패 시점의 보상 트랜잭션이 복구해야 할 대상을 명확히 정의할 수 없다면 구조 설계의 오류임을 체감함

---

## 2.2 100명 동시성 테스트 중 JPA 영속성 컨텍스트 Stale Version 충돌

### 📌 문제 현상 (Issue)

직원 100명이 동일 상품(재고 100개)을 동시 발주하고 관리자가 100건을 동시 승인할 때, `@Version` 및 비관적 락(`findByIdWithLock`)이 적용되어 있음에도 불구하고 일부 트랜잭션에서 충돌이 발생했다.

```text
org.springframework.orm.ObjectOptimisticLockingFailureException:
    Row was updated or deleted by another transaction
    : [com.jstudy.inout.stock.entity.Item#42]

```

### 🔍 원인 분석 (Cause)

JPA 1차 캐시는 트랜잭션 단위로 유지된다. 동일 트랜잭션 내에서 특정 `Item`을 이미 조회한 이력이 있다면, 이후 `findByIdWithLock`을 호출했을 때 DB에는 `FOR UPDATE` 락을 정상적으로 잡지만, 반환되는 Java 객체 인스턴스는 1차 캐시에 남아 있던 과거 시점의 객체(Stale Version)가 반환된다.
이로 인해 flush 시점에 Hibernate가 구버전의 version으로 `UPDATE ... WHERE version=X` 쿼리를 전송하여 `OptimisticLockingFailureException`이 발생했다.

### 🛠️ 해결 방법 (Solution)

락 획득 직후 `entityManager.refresh(item, LockModeType.PESSIMISTIC_WRITE)`를 호출하여 **DB의 최신 데이터와 version 값을 영속성 컨텍스트에 강제 동기화**했다.

### 💡 성과 및 깨달음 (Insight)

* 100명 동시 승인 테스트 결과, **재고 100개에서 정확히 0으로 차감 완료 및 동시성 예외 0건 달성**
* **비관적 락 쿼리 성공이 영속성 컨텍스트(1차 캐시)의 신선도를 보장하지는 않는다.** 락을 획득한 후에는 반드시 `refresh`를 통해 캐시를 동기화해야 한다.

---

## 2.3 반려·환불된 발주가 일괄 승인으로 다시 '승인'되던 문제 — 잠금 뒤에 상태를 다시 확인

### 📌 문제 현상 (Issue)

본사 발주 목록의 [일괄 승인]에 이미 반려·환불이 끝난 발주를 넣으면 '승인'으로 바뀌고 배송까지 만들어졌다. 점주에게 돈은 돌려줬는데 물건은 나가는 상태가 된다. 결제 전(직원 기안)·취소된 발주도 같은 경로로 결제 없이 재고가 빠지고 승인됐다.

### 🔍 원인 분석 (Cause)

* 단건 승인(`approveOrder`)은 '점주 결제 완료' 상태인지 확인한 뒤 `processSingleOrderApproval`을 불렀지만, 일괄 승인(`bulkApproveOrders`)은 확인 없이 바로 불렀다.
* `processSingleOrderApproval` 자체는 상태를 보지 않고 '대기(WAITING) 품목'만 골랐다. 반려된 발주는 대기 품목이 0개라 재고 검사를 그냥 통과했고, 그대로 주문을 APPROVED로 바꾸고 배송을 만들었다.
* 단건 승인도 상태를 잠금 **전에** 확인했기 때문에, 그사이 다른 관리자가 반려하면 같은 일이 생길 수 있었다.

### 🛠️ 해결 방법 (Solution)

주문 행을 잠근(`findByIdForUpdateWithDetails`) **직후** `processSingleOrderApproval` 안에서 상태를 다시 확인한다. 점주 결제 완료(또는 AI 자동발주 초안)가 아니면 `INVALID_ORDER_STATUS`로 거부한다. 일괄 승인은 이 실패를 해당 건의 실패 사유로 담고 나머지 건을 계속 처리한다.

회귀 테스트: `OrderApprovalPartialStockTest`의 `bulkApprove_rejectedOrder_staysRejected`, `bulkApprove_unpaidOrder_notApproved`. 상태 확인을 지우면 두 테스트가 실패하는 것을 확인했다.

### 🛠️ 이어서 막은 것 — 품목별 처리가 시작된 발주의 이중 환불

같은 메서드는 재고가 부족하면 **발주 전체 금액**을 돌려준다. 이는 "모든 품목이 아직 대기 중"일 때만 맞다. 품목 일부를 먼저 반려(부분 환불)한 발주가 이 경로로 들어오면 그 금액이 두 번 나간다. 그래서 승인(`processSingleOrderApproval`)과 전체 반려(`processSingleOrderRejection`) 모두 대기 품목 수가 전체 품목 수와 같은지 확인하고, 다르면 `INVALID_ORDER_STATUS`로 거부한다. 남은 품목은 품목별 처리(`processOrderItems`)로 마무리한다.

회귀 테스트: `approveAfterReject_refusedAndRefundedOnce`(반려 뒤 들어온 승인 거부·환불 1회), `partiallyProcessedOrder_bulkPathRefused`(일부 처리된 발주의 일괄 승인·반려 거부).

### 💡 성과 및 깨달음 (Insight)

* **"이 상태에서 해도 되는가"는 바꾸는 쪽(잠금을 잡은 쪽)이 확인해야 한다.** 부르는 쪽이 미리 확인하는 것은 잠금 전 값이라 믿을 수 없고, 부르는 곳이 늘면 빠뜨리기 쉽다.

---

## 2.4 예치금 충전 요청을 동시에 두 번 승인하면 두 번 충전되던 문제

### 📌 문제 현상 (Issue)

관리자 두 명이 같은 충전 요청을 동시에 승인하거나 버튼이 두 번 눌리면, 두 요청이 모두 성공해 예치금이 두 번 충전될 수 있었다.

### 🔍 원인 분석 (Cause)

`ChargeService.approveCharge`가 충전 요청을 잠그지 않고 `findById`로 읽은 뒤 "대기 중(PENDING)인지"만 확인했다. 두 트랜잭션이 동시에 읽으면 둘 다 PENDING을 보고 각각 `chargeDeposit`을 실행한다. `ChargeRequest`에는 `@Version`도 없어 나중 커밋을 막을 장치가 없었다.

### 🛠️ 해결 방법 (Solution)

`ChargeRequestRepository.findByIdForUpdate`(비관적 쓰기 잠금)로 요청을 읽고 상태를 확인한다. 두 번째 승인은 첫 번째가 끝날 때까지 기다린 뒤 APPROVED를 보고 `ALREADY_PROCESSED`로 거부된다. 반려(`rejectCharge`)도 같은 방식으로 읽는다.

회귀 테스트: `ChargeApproveConcurrencyTest` — 두 스레드가 동시에 승인해 한 번만 충전되는지 확인한다. 잠금을 빼면 실패하는 것을 확인했다.

### 💡 성과 및 깨달음 (Insight)

* **"확인하고 바꾸기"는 잠금 없이 하면 확인이 아니다.** 돈이 움직이는 상태 전이에는 확인 전에 잠금을 잡는다.

## 2.5 재고를 바꿔도 저재고 알림·대시보드가 몇 분 동안 예전 숫자를 보여 주던 문제

### 📌 문제 현상 (Issue)

발주 승인으로 재고가 줄거나, 재고를 조정하거나, 안전재고 기준을 바꾸거나, 상품을 삭제해도 저재고 알림과 본사 대시보드 숫자가 최대 3~5분 늦게 바뀌었다.

### 🔍 원인 분석 (Cause)

저재고 알림(`STOCK_ALERTS`)과 대시보드(`DASHBOARD_SUMMARY`)는 Redis에 3~5분 저장해 두고 쓴다. 그런데 저장한 값을 비우는 설정(`@CacheEvict`)이 상품 등록과 입고(`receiveStock`)에만 붙어 있었다.

### 🛠️ 해결 방법 (Solution)

본사 재고 수량이나 저재고 기준을 바꾸는 메서드에 같은 비우기 설정을 붙였다.
* `StockAdmService`: `adjustStock`, `updateStock`, `deleteStock`
* `OrderApprovalTxService.processSingleOrderApproval`
* `OrderAdmService.processOrderItems`
* 전체 반려는 재고를 바꾸지 않으므로 대시보드만 비운다.

회귀 테스트: `StockCacheEvictionTest`. 테스트 환경에는 Redis가 없어 캐시가 실제로 동작하지 않으므로, 각 메서드에 비우기 설정이 붙어 있는지 확인한다.

### 💡 성과 및 깨달음 (Insight)

* **캐시를 추가할 때는 "이 값을 바꾸는 곳"을 모두 찾아 비우기를 붙인다.** 읽는 곳은 하나여도 바꾸는 곳은 여러 군데다.

---

## 2.6 신고 처리를 동시에 하면 일부가 거절·취소되던 문제 — 잠금 조회의 버전 충돌과 넓은 잠금 범위

### 📌 문제 현상 (Issue)

H2 테스트는 모두 통과했지만, 로컬 MySQL에 서로 다른 발주의 신고 처리를 동시에 6건 보내자 문제가 나왔다.

* 수량 확인 6건 중 3건이 409 `CONCURRENCY_ERROR`로 거절됐다 (같은 상품이 들어 있을 뿐 서로 다른 신고였다).
* 환불은 일부가 `Deadlock found when trying to get lock`(MySQL 1213)으로 취소되고 500으로 나갔다.

실패한 요청은 전부 롤백되어 재고와 예치금은 틀어지지 않았다.

### 🔍 원인 분석 (Cause)

* **버전 충돌**: 주문 품목을 읽을 때 `Item`도 함께 읽혀 1차 캐시에 들어 있다. 이 상태에서 JPQL 잠금 조회(`findByIdWithLock`)를 하면, 잠금을 기다리는 사이 버전이 바뀐 경우 Hibernate가 바로 `StaleObjectStateException`을 던진다. 2.2에서 넣은 "잠근 뒤 `refresh`"까지 가지 못한다.
* **교착 상태**: 환불 끝에 "그 발주의 남은 신고"를 `refId`·상태 조건으로 `FOR UPDATE` 조회했다. 맞는 인덱스가 없어 InnoDB가 다른 발주의 신고 행까지 잠그려고 기다렸다. 예치금을 잡은 트랜잭션은 신고를, 신고를 잡은 트랜잭션은 예치금을 기다렸다. H2는 조건에 맞는 행만 잠가 재현되지 않는다.

### 🛠️ 해결 방법 (Solution)

* 이미 읽어 둔 상품은 잠금 조회 대신 `entityManager.refresh(item, PESSIMISTIC_WRITE)` 한 번으로 잠그면서 다시 읽는다 (`DeliveryIssueService`, `ShortageResendService`).
* 조건 조회는 잠그지 않고 번호만 읽고, 기본 키로 하나씩 잠근다 (`findOpenStockIssueIds` → `findByIdWithLock`).
* 교착 상태·잠금 실패도 버전 충돌처럼 409 `CONCURRENCY_ERROR`로 응답한다 (`ConcurrencyFailureException`).

회귀 테스트: `DeliveryIssueFlowTest.waitsForOtherStockChange`, `GlobalExceptionHandlerConcurrencyTest`. 교착 상태는 H2에서 재현되지 않아 처음에는 MySQL에 직접 동시에 요청을 보내 확인했다. 2026-12-24에 테스트 DB를 MySQL 8(Testcontainers)로 옮기고 `DeliveryIssueFlowTest.refundDoesNotWaitForOtherOrdersReport`를 추가했다. 조건으로 잠그던 예전 방식으로 되돌리면 이 테스트가 실패한다.

### 💡 성과 및 깨달음 (Insight)

* 잠그는 순서를 맞춰도 **잠그는 범위**가 넓으면 교착 상태가 된다. `FOR UPDATE`는 기본 키나 유니크 키로 찾는다.
* H2에서 통과한 동시성 테스트는 MySQL의 잠금 동작을 보장하지 않는다.

---

## 2.7 같은 매장 직원 두 명이 같은 상품을 따로 기안하면 두 건 다 점주에게 가던 문제

### 📌 문제 현상 (Issue)
- 직원은 다른 직원이 이미 기안했는지 알 수 없었다. 점주가 두 건을 모두 결제하면 두 배로 주문된다.

### 🔍 원인 분석 (Cause)
1. 기안할 때 본사 재고만 확인하고, 같은 매장의 다른 발주는 보지 않았다.
2. 겹침 확인을 넣어도 동시에 누르면 놓쳤다. 상품 행을 잠그고 기다렸지만, MySQL 기본 격리 수준(REPEATABLE READ)은 거래를 시작할 때의 모습만 보여 줘 방금 저장된 기안이 보이지 않았다.

### 🛠️ 해결 방법 (Solution)
- 저장하기 직전에 같은 매장의 아직 받지 않은 발주와 비교하고, 직원이 확인하지 않은 겹침이 있으면 접수하지 않는다(`DUPLICATE_ORDER_DRAFT`). 화면은 누가 무엇을 몇 개 보냈는지 보여 주고 [겹치는 상품 빼기]·[그래도 신청하기]를 고르게 한다.
- `submitOrderRequest`를 `READ_COMMITTED`로 실행해, 잠금을 얻은 뒤에는 최신 내용을 읽는다. 상품은 번호 순서로 잠근다.
- 실제 MySQL에서 두 직원이 동시에 신청(6번씩): `READ_COMMITTED`가 없으면 6번 모두 두 건 다 접수, 있으면 6번 모두 한 건만 접수.
- 회귀 테스트: `OrderOverlapFlowTest`. 테스트용 H2는 원래 READ COMMITTED라 격리 수준을 되돌린 실수는 잡지 못한다.

### 💡 성과 및 깨달음 (Insight)
- 잠금은 차례를 지키게 할 뿐, 최신 내용을 보여 주지는 않는다. 기다린 뒤 무엇을 읽는지도 함께 정해야 한다.
- "확인했음" 표시 대신 확인한 발주 번호를 받으면, 안내를 본 뒤에 새로 생긴 겹침도 다시 알릴 수 있다.

---

## 2.8 같은 상품을 담은 발주 두 건을 동시에 처리하면 한쪽이 실패하던 문제 — 상품을 잠그는 순서

### 📌 문제 현상 (Issue)

같은 상품을 서로 다른 순서로 담은 발주를 동시에 처리하면 MySQL이 한쪽을 취소했다(`Deadlock found when trying to get lock`). 취소된 쪽은 전부 되돌려져 돈과 재고는 틀어지지 않지만, 사용자는 409 `CONCURRENCY_ERROR` 안내를 받고 다시 시도해야 한다. 코드를 점검하다 찾았고, 테스트로 재현했다.

* **점주 직접 발주**: 두 점주가 동시에 발주하는 일을 20번 되풀이하자 19~20번 한쪽이 실패했다.
* **발주 전체 승인**: 두 승인이 상품을 잠그는 도중에 겹치게 만들자 한쪽이 실패했다.
* **점주의 기안 결제·반려, 발주 수량 변경·취소**: 본사가 다른 발주를 승인하는 중에 겹치자 네 가지 모두 한쪽이 실패했다.

### 🔍 원인 분석 (Cause)

한쪽이 A→B, 다른 쪽이 B→A로 잠그면 서로가 가진 상품을 기다린다.

* **점주 직접 발주**: `HashMap`에서 꺼내는 순서대로 잠갔다. 이 순서는 상품 번호 순서가 아니고, 담은 순서에 따라 달라질 수 있다.
* **발주 전체 승인**: 품목을 정렬하지 않았다. 게다가 발주를 읽는 첫 조회(`findByIdForUpdateWithDetails`)가 상품까지 조인해 `FOR UPDATE`를 걸고 있었다. 조인한 표의 행도 함께 잠기므로, 정렬할 기회도 없이 담긴 순서대로 상품이 잠겼다. **정렬만 넣은 코드는 테스트가 그대로 실패했다.**
* **점주의 처리 네 가지**: 상품 재고를 쓰지 않는데도 같은 조회 때문에 상품까지 잠갔다.

### 🛠️ 해결 방법 (Solution)

* 점주 직접 발주는 `TreeMap`으로 바꿔 상품 번호 순서로 잠근다.
* `findByIdForUpdateWithDetails`가 함께 읽는 범위를 **발주와 발주 품목**으로 줄였다. 상품·신청자·매장은 잠그지 않는다.
* 전체 승인은 이렇게 읽은 품목을 `itemId` 순서로 정렬한 뒤 상품을 하나씩 잠근다. 전체 반려와 점주의 기안 결제·반려, 수량 변경·취소는 재고를 쓰지 않아 상품을 잠그지 않는다.
* 품목까지 빼고 발주만 잠그는 방법은 쓰지 않았다. 품목을 나중에 따로 읽으면, 트랜잭션이 먼저 읽은 것이 있을 때 MySQL이 그 시점의 데이터를 보여 준다. 그래서 수량 변경 두 건이 겹치자 뒤 변경이 예전 수량으로 차액을 계산했다(최종 결제액 2,000원이어야 하는데 10,000원). 처음에 이렇게 고쳤다가 테스트로 찾아 바로잡았다.

```java
OrderRequest order = orderRequestRepository.findByIdForUpdateWithDetails(orderId)...;   // 발주와 품목만 잠근다
List<OrderDetail> waitingDetails = order.getOrderDetails().stream()
        .filter(detail -> detail.getStatus().isWaiting())
        .sorted(Comparator.comparing(detail -> detail.getItem().getItemId()))
        .toList();
```

회귀 테스트: `ItemLockOrderTest`. 승인 테스트는 겹치는 순간을 우연에 맡기지 않는다. 가운데 상품을 먼저 잠가 두 승인을 멈추게 한 뒤 놓아준다. 표에 행이 적으면 MySQL이 표를 통째로 훑어 문제가 가려지므로, 상품 400개와 다른 발주 60건을 채워 둔다.

### 💡 성과 및 깨달음 (Insight)

* `FOR UPDATE`를 조인 조회에 걸면 **조인한 표의 행까지 잠긴다.** 잠그는 순서를 정하려면 먼저 무엇이 잠기는지 봐야 한다 (`performance_schema.data_locks`로 확인했다).
* 동시성 테스트가 통과해도 두 작업이 정말 겹쳤는지는 따로 확인해야 한다. 처음 쓴 승인 테스트는 고치기 전 코드에서도 통과했다.
* 잠금 범위를 줄일 때는 **그 잠금이 함께 지켜 주던 값**이 무엇인지 본다. 품목은 잠그면서 읽은 덕분에 늘 최신 값이었다.

---

## 2.9 같은 점주의 결제 두 건이 겹치면 1일 한도를 넘겨 결제되던 문제 — 잠갔지만 예전 값

### 📌 문제 현상 (Issue)

1일 한도가 3,000원인 점주가 2,000원짜리 직접 발주 두 건을 동시에 하면 **둘 다 결제됐다.** 예치금은 정확히 4,000원 빠졌지만 한도 검사가 소용없었다. 2.8의 잠금을 고치며 한도 계산을 함께 살펴보다 찾았고, 테스트로 재현했다.

### 🔍 원인 분석 (Cause)

점주 행을 `FOR UPDATE`로 잠그고는 있었다. 그런데 그 전에 매장을 확인하느라 같은 점주를 이미 읽었다. JPA는 한 트랜잭션에서 이미 읽은 엔티티를 다시 조회해도 메모리에 있는 값을 그대로 쓴다. 그래서 잠금을 기다리는 사이 앞 결제가 사용액을 늘려도, 뒤 결제는 예전 사용액으로 한도를 검사했다. 2.2와 같은 원인이지만, `User`에는 `@Version`이 없어 충돌 오류조차 나지 않았다.

### 🛠️ 해결 방법 (Solution)

세 곳에 흩어져 있던 한도 계산을 `DepositService.consumeDailyLimit` 하나로 모으고, 잠그면서 최신 값을 다시 읽는다.

```java
User payer = getUser(payerId);
entityManager.refresh(payer, LockModeType.PESSIMISTIC_WRITE);   // 잠그면서 다시 읽는다
payer.consumeDailyDeposit(amount);
```

회귀 테스트: `ItemLockOrderTest.concurrentPayments_respectDailyLimit` (직접 발주·기안 결제·수량 변경). 결제하는 사람을 먼저 잠가 두 결제를 모두 기다리게 한 뒤 놓아주고, 한 건만 결제되는지 본다.

### 💡 성과 및 깨달음 (Insight)

* **잠그는 것과 최신 값을 읽는 것은 다르다.** 잠근 뒤에 판단할 값은 반드시 다시 읽는다.
* 고치기 전에는 기안 결제와 수량 변경이 안전했다. 발주를 읽을 때 신청자까지 함께 잠갔기 때문이다. 2.8만 고치면 이 두 곳에도 같은 버그가 생길 수 있어 함께 고쳤다.

---

# SECTION 3. 아키텍처 격리 및 빌드 환경 구축

> 외부 시스템 장애나 빌드 환경의 버전 충돌이 메인 비즈니스 트랜잭션을 저해하지 않도록 격리해야 한다.

---

## 3.1 외부 I/O 강결합 해소 — Spring Events + `@Async` 비동기 아키텍처

### 📌 문제 현상 (Issue)

발주 상태 변경 시 이메일 발송 로직이 메인 트랜잭션 내부에서 동기로 호출되고 있었다. 이로 인해:

* SMTP 서버 응답 지연 시 API 전체 응답 시간이 수 초 이상 증가
* 메일 발송 예외 발생 시 **승인 트랜잭션 전체가 롤백**되어 재고 차감 실패
* 메일은 정상 발송되었으나 이후 DB 트랜잭션이 롤백되어 메일 내용과 실제 데이터가 불일치하는 문제 발생

### 🔍 원인 분석 (Cause)

외부 I/O 호출이라는 부수효과(Side-effect)가 메인 비즈니스 트랜잭션과 동일한 스레드/컨텍스트에서 동기 실행되는 강결합 구조가 원인이었다.

### 🛠️ 해결 방법 (Solution)

1. **이벤트 분리**: `orderId`만 포함하는 lightweight record 이벤트(`OrderStateChangedEvent`) 정의
2. **비동기 이벤트 리스너**: `@Async` 및 `@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)` 적용
3. **독립 ThreadPool 구축**: `AsyncConfig` 내 별도 ThreadPool 설정 (`corePoolSize=8, maxPoolSize=32`)

```java
// OrderNotificationEventListener.java - AFTER_COMMIT 비동기 리스너
@Async("applicationTaskExecutor")
@Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
public void sendOrderStateEmail(OrderStateChangedEvent event) {
    try {
        OrderRequest order = orderRequestRepository.findWithDetailsGraphById(event.orderId()).orElseThrow(...);
        mailComponent.sendOrderStateEmail(order);
    } catch (Exception e) {
        log.error("주문 상태 변경 메일 발송 실패: orderId={}, message={}", event.orderId(), e.getMessage(), e);
    }
}

```

### 💡 성과 및 깨달음 (Insight)

* 메일 서버 장애나 지연이 발생하더라도 메인 API 응답 속도에 영향을 주지 않음
* `AFTER_COMMIT` 설정을 통해 **DB 커밋이 완전히 성공한 건에 대해서만 메일 발송이 이루어지도록 구조적 격리 완료**
* **핵심 도메인 트랜잭션은 자기 자신의 데이터 변경에만 집중하고, 외부 부수효과는 이벤트를 통해 비동기로 분리해야 한다.**

---

## 3.2 Spring Boot 3.5 ↔ SpringDoc(Swagger) `NoSuchMethodError` 의존성 충돌

### 📌 문제 현상 (Issue)

Spring Boot 3.5.x 업그레이 후 서버 구동 시 Swagger UI 접근 과정에서 아래 예외가 발생하며 애플리케이션 시작 실패:

```text
java.lang.NoSuchMethodError:
    'void org.springframework.web.method.ControllerAdviceBean.<init>(java.lang.Object)'
    at org.springdoc.core.providers.SpringDocProviders.getControllerAdvices(...)

```

### 🔍 원인 분석 (Cause)

* Spring 6.2부터 `ControllerAdviceBean(Object)` 생성자 시그니처가 삭제됨
* Gradle의 `dependency-management` 플러그인이 SpringDoc 버전을 2.5.0으로 다운그레이드하여 충돌 발생
* `build.gradle`에 2.8.6을 명시했으나 **런타임 클래스패스 상에 2.5.0 구버전 jar가 우선 배치**되어 발생한 문제

### 🛠️ 해결 방법 (Solution)

`build.gradle`에 `resolutionStrategy.force` 구문을 추가하여 런타임 의존성 버전을 강제로 고정했다.

```groovy
ext {
    springdocVersion = '2.8.6'
}

configurations.all {
    resolutionStrategy {
        force "org.springdoc:springdoc-openapi-starter-webmvc-ui:${springdocVersion}",
              "org.springdoc:springdoc-openapi-starter-webmvc-api:${springdocVersion}",
              "org.springdoc:springdoc-openapi-starter-common:${springdocVersion}"
    }
}

```

### 💡 성과 및 깨달음 (Insight)

* 런타임 `NoSuchMethodError` 해결 및 Swagger UI 정상 작동 확인
* **소스 코드의 import 버전보다 실제 런타임 클래스패스에 로드되는 jar 버전이 우선함**을 확인하고, 의존성 충돌 시 `gradle dependencyInsight`를 통한 검증 절차를 정립함

---

# SECTION 4. Security & OAuth2 소셜 로그인 연동

> 환경 설정의 우선순위와 DB 엔티티 제약조건을 고려하여 안정적인 인증 체계를 구축한다.

---

## 4.1 프로퍼티 우선순위 덮어쓰기 및 소셜 신규 유저 DB 제약(NOT NULL) 예외 처리

### 📌 문제 현상 (Issue)

1. `application-secret.properties`에 Google OAuth2 실제 키가 기재되어 있음에도, 로컬(`dev` 프로필)에서 구글 로그인 시 `401 invalid_client` 에러 발생
2. 최초로 구글 로그인을 시도하는 신규 사용자의 경우 `phone` 및 `birthday` 컬럼의 `NOT NULL` 제약 조건 위반(`DataIntegrityViolationException`)으로 회원가입 실패

### 🔍 원인 분석 (Cause)

* **프로퍼티 덮어쓰기**: Spring Boot의 프로퍼티 우선순위에 의해 `application-dev.properties`가 `application.properties`보다 높은 우선순위를 가짐. `dev` 파일 내에 더미 리터럴이 하드코딩되어 있어 `secret` 파일의 실제 키가 무시됨
* **DB NOT NULL 제약**: 구글 OAuth2 응답에는 전화번호/생년월일이 포함되지 않으나, `User` 엔티티에는 해당 필드가 `nullable = false`로 지정되어 있어 발생함

### 🛠️ 해결 방법 (Solution)

1. `application-dev.properties` 내 구글 키 설정을 placeholder 방식(`${GOOGLE_CLIENT_ID:DUMMY}`)으로 변경하여 `secret` 파일 값이 존재할 경우 우선 적용되도록 수정
2. `OAuthAttributes.toEntity()` 내 소셜 로그인 신규 유저 생성 시 기본 Placeholder 값(`phone: ""`, `birthday: 1970-01-01`)을 명시적 주입

```java
// OAuthAttributes.java - 신규 소셜 유저 생성 시 Placeholder 설정
public User toEntity() {
    return User.builder()
            .email(email)
            .name(name != null ? name : "소셜사용자")
            .password(UUID.randomUUID().toString())
            .phone("")                          // 소셜 로그인 기본 Placeholder
            .birthday(LocalDate.of(1970, 1, 1)) // 소셜 로그인 기본 Placeholder
            .provider(provider)
            .providerId(providerId)
            .build();
}

```

### 💡 성과 및 깨달음 (Insight)

* 로컬 및 배포 환경에서 구글 소셜 로그인 ➔ 자동 회원가입 ➔ JWT 발급 전체 프로세스 정상화
* **프로필 전용 파일(`application-dev.properties`)이 기본 파일보다 상위 우선순위를 가짐**을 확인하고, 더미 키 배치 시에도 Placeholder 구조를 유지해야 함을 체득함
* 외부 소셜 응답 데이터와 내부 DB 제약조건 간 차이가 존재할 때는 적절한 **Placeholder 전략 또는 회원 프로필 보완 플로우**가 필수적임을 파악함

---

# SECTION 5. 공통 응답·예외 체계 정비

> 실패 응답의 상태 코드·resultCode·문구는 프론트엔드와의 약속이다. 약속이 한곳에 정의되어 있지 않으면 호출하는 곳마다 조금씩 어긋난다.

---

## 5.1 실패 응답의 상태·resultCode가 곳곳에서 어긋나던 문제 — `ErrorCode` 단일화

### 📌 문제 현상 (Issue)

1. 로그인 실패 응답의 `resultCode`가 `null`로 나갔다.
2. `@PreAuthorize`에 막힌 요청이 403이 아니라 **500**으로 응답했다.
3. 이메일 중복처럼 이미 있는 데이터와 충돌하는 요청이 409가 아니라 400으로 응답했다.
4. 실패를 알리는 방식이 세 갈래였다.
   - `ServiceResult.fail()` (반환값에 실패를 담음)
   - 상태 코드를 클래스마다 고정한 하위 예외(`AuthFailException` 401, `ResourceNotFoundException` 404, `UnauthorizedException` 403)
   - 메시지만 받고 상태는 항상 400인 `InoutException(String)`

### 🔍 원인 분석 (Cause)

* **값의 기준이 한곳에 없음**: 상태 코드·resultCode·문구를 호출하는 곳마다 직접 적었다. 같은 오류도 API마다 다르게 나갈 수 있었다.
* **오버로딩 선택 문제**: `fail(String, Object, int)`와 `fail(String, String, int)`가 함께 있어, `null`을 넘기면 컴파일러가 더 구체적인 `String` 버전을 골랐다. data 자리에 넣으려던 `null`이 resultCode 자리에 들어갔다.
* **필터와 DispatcherServlet의 차이**: URL 규칙의 403은 필터 단계의 `CustomAccessDeniedHandler`가 처리하지만, `@PreAuthorize` 거부는 DispatcherServlet 안에서 발생한다. 이 예외를 처리하는 핸들러가 없어 `Exception` 핸들러(500)에 잡혔다.

### 🛠️ 해결 방법 (Solution)

1. **`ErrorCode` Enum(87개)** 으로 상태·resultCode(상수 이름)·기본 문구를 한곳에 정의했다.
2. `InoutException`은 `ErrorCode`로만 만들 수 있게 바꿨다. 호출하는 쪽은 상황에 맞는 문구만 바꿀 수 있고, 상태와 resultCode는 바꿀 수 없다.
3. `ResponseResult`의 실패 응답은 `build` 한 메서드에서 `code.getStatus()`를 상태 줄과 `header.status` 양쪽에 넣는다.
4. `GlobalExceptionHandler`에 `AccessDeniedException` 핸들러를 추가해 `@PreAuthorize` 거부를 403 `AUTH_403`으로 맞췄다.
5. 사용처가 없어진 클래스를 삭제했다: 하위 예외 3개, `ErrorResponse`, 그리고 마지막으로 **`ServiceResult`**. 실패가 모두 예외로 옮겨진 뒤 `ServiceResult`는 성공 문구만 전달하고 있었고(컨트롤러 5곳 중 4곳은 반환값을 쓰지 않음), 서비스 성공 반환값을 `void`로 바꿨다.

```java
// Before
throw new InoutException("이미 가입된 이메일 입니다.");          // 상태는 항상 400
public ServiceResult addUser(UserInput userInput) { ... return ServiceResult.success(); }

// After
throw new InoutException(ErrorCode.DUPLICATE_EMAIL);           // 409, 기본 문구는 ErrorCode가 제공
public void addUser(UserInput userInput) { ... }                // 예외 없이 끝나면 성공
```

### 💡 성과 및 깨달음 (Insight)

* 상태 줄·`header.status`·resultCode가 항상 같은 `ErrorCode`에서 나오고, `ErrorCodeTest`가 87개 상수의 상태 범위·문구 규칙·내부 정보 노출을 한 번에 검사한다.
* 프론트엔드는 문구가 아니라 resultCode로 화면 동작을 나눈다(잔액 부족 → 충전 버튼, 낡은 데이터 → 다시 불러오기).
* **실패는 반환값이 아니라 예외로 알려야 `@Transactional`이 롤백한다.** `return fail()`은 메서드가 정상 종료된 것이라 앞에서 저장한 데이터가 커밋된다.
* **항상 통과하는 테스트는 아무것도 지키지 않는다.** 서비스가 성공만 반환하는데 `isSuccess()`를 검사하던 테스트 4곳을 정리했다.
* 문구 작성 규칙: [`study/ERROR_MESSAGE_GUIDE.md`](study/ERROR_MESSAGE_GUIDE.md), 전체 변경 내역: [PR #1](https://github.com/jieunstudy0/INOUT/pull/1)


---

## 5.2 알림을 저장하는 리스너 때문에 동시 발주 승인이 모두 멈추던 문제 — 커밋 이후 작업은 다른 스레드로

### 📌 문제 현상 (Issue)

화면 안 알림 기능을 붙인 뒤 `StockConcurrencyTest`(같은 상품 100건 동시 승인)가 실패했다.
`HikariPool - Connection is not available, request timed out after 30000ms (total=10, active=10, idle=0, waiting=73)`.
기능 자체(알림 저장)는 단독 테스트에서 잘 동작했다.

### 🔍 원인 분석 (Cause)

* 알림은 `@TransactionalEventListener(AFTER_COMMIT)` + `@Transactional(REQUIRES_NEW)`로 저장했다.
* **AFTER_COMMIT 시점에도 요청 스레드는 원래 DB 연결을 아직 쥐고 있다.** 연결 반납은 그 뒤 정리 단계(afterCompletion)에서 일어난다.
* 같은 스레드에서 REQUIRES_NEW로 새 트랜잭션을 열면 **연결을 하나 더** 잡는다.
* 동시에 10개 넘는 요청이 들어오면, 풀의 연결 10개를 모두 "첫 번째 연결"이 차지한 채 각자 "두 번째 연결"을 기다려 아무도 진행하지 못한다.
* 메일 리스너는 처음부터 `@Async`라 문제가 없었다. 알림 리스너만 같은 스레드에서 돌았다.

### 🛠️ 해결 방법 (Solution)

알림 리스너에도 `@Async("applicationTaskExecutor")`를 붙여 별도 스레드에서 저장한다.
요청 스레드는 커밋 후 곧바로 연결을 반납하고, 알림 저장은 풀에 여유가 생겼을 때 이뤄진다.
알림 테스트는 비동기 저장을 잠깐 기다렸다 확인하도록 바꿨다 (`NotificationAwait`).

* **코드**: `notification/service/NotificationEventListener`
* **검증**: `StockConcurrencyTest`(100건 동시 승인)가 다시 통과. `@Async`를 빼면 같은 오류로 실패한다.

### 💡 성과 및 깨달음 (Insight)

* **"커밋 이후"는 "연결 반납 이후"가 아니다.** AFTER_COMMIT에서 DB를 쓰면 연결을 두 개 잡는다는 점을 기억한다.
* 단독 테스트로는 보이지 않고 **동시성 테스트에서만 드러나는 문제**였다. 동시성 테스트를 지워 두지 않은 덕분에 배포 전에 잡았다.

---

## 5.3 관리자 권한 체크박스가 저장되지 않고, 관리자를 저장하면 권한이 지워지던 문제 — boolean `isXxx` 필드의 JSON 이름

### 📌 문제 현상 (Issue)

본사 회원 상세에서 '관리자 권한'을 체크해도 저장되지 않았다. 반대로 관리자 계정의 정보를 수정·저장하면 관리자 권한이 지워졌다. 회원 카드의 '관리자'·'잠김' 표시도 한 번도 나오지 않았다.

### 🔍 원인 분석 (Cause)

* DTO 필드가 `private boolean isAdmin`이면 Lombok이 getter를 `isAdmin()`으로 만든다. Jackson은 이 getter를 보고 JSON 이름을 `admin`으로 정한다.
* 응답은 `"admin"`으로 나가는데 화면은 `isAdmin`을 읽어 늘 false였다. 요청의 `"isAdmin"`은 이름이 맞는 쓰기 경로(setter·이름이 같은 필드)가 없어 버려졌고, `"admin"`으로 보내도 마찬가지였다. 그래서 서버는 항상 "관리자 아님"을 받았고, 기존 관리자라면 권한을 지웠다.
* 본인 권한을 빼거나 마지막 관리자를 없애는 것을 막는 장치도 없었다.

### 🛠️ 해결 방법 (Solution)

* `isAdmin`·`isLocked` 필드에 `@JsonProperty("isAdmin")`처럼 이름을 직접 적었다 (`AdminUserDto`, `UserDetailDto`, `OwnerUserDto`).
* `updateUserByAdmin`이 수정하는 관리자 id를 받아, 관리자로 일할 수 없게 되는 변경(권한 빼기·휴직·퇴사)에서 본인이면 `SELF_ADMIN_CHANGE_FORBIDDEN`, 로그인할 수 있는 마지막 관리자면 `LAST_ADMIN_REQUIRED`로 거부한다.

회귀 테스트: `AdminUserUpdateGuardTest` — JSON 읽기·쓰기 이름과 본인·마지막 관리자 보호를 확인한다. `@JsonProperty`를 빼면 실패하는 것을 확인했다.

### 💡 성과 및 깨달음 (Insight)

* **boolean 필드 이름을 `isXxx`로 짓지 않거나, 짓는다면 JSON 이름을 직접 적는다.** 컴파일 에러도 런타임 오류도 없이 값만 조용히 사라진다.
* 화면에서 보내는 값이 서버에 실제로 들어가는지는 요청 → 저장 → 다시 조회로 확인해야 한다.

---

## 5.4 AI가 고쳐 쓴 실사 숫자를 이어 붙여 "확실하다"며 잘못 읽던 문제

### 📌 문제 현상 (Issue)

재고 실사 영수증에서 4를 줄로 긋고 옆에 6을 적은 칸을 AI가 **46**으로 읽고 '확실함'으로 표시했다(같은 영수증 3번 중 2번). 확실하다고 나오면 화면에 노란 표시가 없어 직원이 그냥 넘길 수 있고, 기록 0 → 46으로 재고가 크게 부풀려질 수 있었다.

### 🔍 원인 분석 (Cause)

* 프롬프트에 "고쳐 쓴 숫자는 마지막 숫자를 읽어라"만 있고, **지운 숫자를 새 숫자와 이어 붙이지 말라**는 규칙이 없었다. 모델은 나란히 있는 두 글자를 두 자리 수로 읽었다.
* 서버는 모델이 준 `confident` 값을 그대로 믿었다. 모델의 자기 평가를 확인할 다른 장치가 없었다.

### 🛠️ 해결 방법 (Solution)

1. **프롬프트:** "줄을 그어 지운 숫자는 숫자가 아니다. 지운 숫자와 새 숫자를 이어 붙이지 마라(4 지우고 6 → 46이 아니라 6)"를 넣고, 고친 흔적이 있으면 `corrected: true`로 알려 달라고 했다.
2. **서버 검사 (`AiStockCountReader.parse`):** 모델이 확실하다고 해도 다음은 '확인 필요'로 낮춘다. 값은 지우지 않고 직원이 영수증과 비교해 고르게 둔다.
   * `corrected: true`인 칸
   * 출력 때 기록보다 `max(20, 기록×2)` 넘게 늘어난 값. 지운 숫자를 이어 붙여 읽으면 이런 모양이 된다. 기록 수량은 AI에게 보내지 않고 이 검사에만 쓴다.

회귀 테스트: `AiStockCountReaderTest`의 `parse_correctedCell_notConfident`, `parse_suspiciousIncrease_notConfident`, `suspiciousIncrease_threshold`. 두 검사를 빼면 앞의 두 테스트가 실패하는 것을 확인했다.
실제 확인: 같은 영수증을 고친 뒤 3번 보내 3번 모두 4번 줄을 6, '확인 필요'로 읽었다. 이 3번에서는 프롬프트 수정만으로 맞게 읽었고, 서버 검사는 모델이 다시 틀릴 때를 대비한 안전장치다.

### 💡 성과 및 깨달음 (Insight)

* **모델의 "확실함"은 모델 자신의 평가일 뿐이다.** 돈·재고로 이어지는 값은 모델 밖의 기준(기록 수량과의 차이)으로 한 번 더 걸러야 한다.
* AI 결과는 같은 입력에서도 매번 다를 수 있어서, 한 번 맞았다고 끝내지 않고 여러 번 돌려 확인해야 한다.

## 5.5 본사 예치금 거래 이력이 비어 보이고, 이번 달 발주 결제가 늘 0원이던 문제

### 📌 문제 현상 (Issue)

본사 [예치금 → 거래 이력]에서 위쪽 합계(전체 잔액·이번 달 충전)는 나오는데 아래 목록은 "내역이 없습니다"였다. [수동 지급]의 가맹점 고르기 칸도 비어 있었다. "이번 달 발주 결제" 합계는 결제가 있어도 늘 0원이었다.

### 🔍 원인 분석 (Cause)

* 목록 조회 JPQL이 `d.depositAccount.user.name`처럼 점으로 이어 써서 **안쪽 조인(INNER JOIN)** 이 됐다. 예치금 계좌는 매장(store)에 묶이는데, 데모 데이터는 계좌에 점주(user)를 넣지 않아 모든 내역이 조인에서 빠졌다. 합계 쿼리는 user를 거치지 않아 숫자만 나왔다.
* 이번 달 결제 합계 쿼리는 `type = 'USE'`를 찾았지만 `TransactionType`에는 `CHARGE·PAYMENT·REFUND`뿐이다. 문자열이라 컴파일 오류가 나지 않았다.
* "거래 후 잔액"은 그 거래 당시 잔액(`balanceAfter`)이 아니라 계좌의 **지금** 잔액을 보여 주고 있었다.

### 🛠️ 해결 방법 (Solution)

* 목록 쿼리를 `JOIN d.depositAccount a LEFT JOIN a.user u LEFT JOIN a.store s`로 바꾸고, 검색은 매장명과 점주 이름 둘 다로 한다. 가맹점 이름은 매장명을 먼저 쓴다.
* 결제 합계는 `PAYMENT`로 고쳤다. 거래 후 잔액은 내역의 `balanceAfter`를 쓴다.
* 데모 데이터의 계좌에도 점주를 연결했다 (실제 서비스 코드 `DepositService`는 원래 연결한다).

회귀 테스트: `DepositHistoryAdminQueryTest` 3개. 쿼리를 예전(안쪽 조인·`'USE'`)으로 되돌리면 3개 모두 실패하는 것을 확인했다.

### 💡 성과 및 깨달음 (Insight)

* JPQL에서 연관을 점으로 이어 쓰면 안쪽 조인이 된다. 비어 있을 수 있는 연관은 `LEFT JOIN`을 직접 적는다.
* 쿼리 안의 enum 값은 문자열이라 이름이 틀려도 컴파일이 통과한다. 합계처럼 "0이어도 이상해 보이지 않는" 값은 테스트로 지킨다.

---

## 5.6 본사 AI 발주 초안이 상품 32종 전부, 2억 8천만 원으로 나오던 문제

### 📌 문제 현상 (Issue)

본사 [AI 발주 초안 생성]을 누르면 상품 32종 전부에 350~400개씩, 합계 283,503,000원짜리 초안이 생겼다. 화면에는 "AI 자동 발주"라고 나왔다. 실제 매장 출고량으로 다시 계산하면 8종, 약 255만 원이면 됐다.

### 🔍 원인 분석 (Cause)

* **수요를 잘못 셌다.** "최근 7일 소진량"을 본사 재고 '사용' 이력 전부(`StockUsageHistory`)로 셌다. 이 이력에는 매장 출고뿐 아니라 창고 조정도 섞인다. 데모 데이터는 상품마다 400개를 넉넉히 넣고, 남은 여유분을 어제 날짜 '사용'으로 빼서 숫자를 맞췄다. 그래서 품목마다 하루에 300~400개가 나갔다고 읽었다 (원두: 실제 매장 출고 53개 → 355개로 읽음).
* **계산식이 지금 재고를 빼지 않았다.** "안전재고 부족분 + 일주일 치 전부"를 주문해, 창고에 240개가 있어도 일주일 치를 통째로 더 샀다.
* **AI 답이 잘렸는데 모른 채 넘어갔다.** 출고 한도 4,096 토큰에 32종의 긴 근거 문구를 받다가 JSON이 중간에 끊겼다. `gemini-2.5-flash`의 생각(thinking) 토큰도 한도에서 빠진다. 규칙 계산으로 넘어갔지만 초안에는 여전히 "AI 자동 발주"라고 적혔다.

### 🛠️ 해결 방법 (Solution)

* 수요는 **본사가 승인해 매장으로 내보낸 수량**만 센다 (`OrderDetailRepository.sumShippedToStoresByItem` — 승인된 상세, 본사 구매 발주 제외, 처리일 기준 7일).
* 수량은 `(안전재고 + 7일 출고) − 지금 재고`로 계산한다 (`ReorderPlanner`). AI에게도 이 계산값을 함께 주고, AI 답은 계산과 맞춰 본다: 계산상 필요 없는 상품은 빼고, 계산값의 2배를 넘는 수량은 계산값으로 바꾼다.
  * 이후 7일 고정 대신 공급처마다 다른 입고 기간을 쓰고, 이미 주문한 수량도 빼도록 바꿨다.
* AI 요청은 JSON만 받게 하고(`responseMimeType`), flash 계열은 생각 토큰을 끄고, 한도를 8,192로 올리고, 근거 문구를 60자 이내로 줄였다.
* 규칙 계산으로 넘어가면 근거 앞에 `[규칙 계산]`, 메모와 제목에 "규칙 계산 발주", 화면 알림에 "AI 응답을 받지 못해 규칙 계산으로…"를 보여 준다.
* 데모 데이터는 남은 여유분을 '사용'으로 남기지 않고, 첫 입고 수량과 이후 이력의 결과 재고에서 뺀다.

회귀 테스트: `ReorderPlannerTest` 3개, `ShippedToStoresQueryTest` 1개. 계산식을 예전(지금 재고를 빼지 않음)으로, 쿼리를 본사 구매 발주까지 세도록 되돌리면 각각 실패하는 것을 확인했다.

### 💡 성과 및 깨달음 (Insight)

* "최근 소진량"처럼 이름이 그럴듯한 숫자도 어떤 기록을 더한 것인지 확인한다. 조정·폐기처럼 수요가 아닌 기록이 섞이면 계산 전체가 틀어진다.
* AI가 실패해 대체 경로로 갔으면 결과에 그 사실을 남긴다. 사람은 "AI가 판단했다"고 믿고 숫자를 덜 의심한다.
* 금액은 아직 매장 판매가(`Item.unitPrice`)로 셈한다. 본사가 협력사에서 사 오는 원가 칼럼이 없어서다. 실제 구매 금액은 이보다 낮다.

---

## 5.7 AI 발주 상세에서 "배송 정보를 찾을 수 없습니다"가 뜨고, 입고해도 본사 재고가 늘지 않던 문제

### 📌 문제 현상 (Issue)

* 본사 [발주 → AI 발주 제안]에서 초안 상세를 열면 바로 "배송 정보를 찾을 수 없습니다" 알림이 떴다.
* AI 제안 품목 중 일부만 승인하고 나머지를 반려하면, 처리 도중 같은 알림과 함께 실패했다.
* 승인 후 배송을 '완료'로 바꿔도 본사 창고 재고는 그대로였다.

### 🔍 원인 분석 (Cause)

* 상세 화면이 발주 상태와 상관없이 배송 정보를 물었다. 배송은 본사 승인 뒤에 생기므로, 승인 전 초안은 404가 났고 공통 오류 알림이 떴다.
* 품목 결정이 끝났을 때 배송을 만드는 코드(`createDeliveryIfAbsentForCompletedOrder`)는 발주가 '승인 완료(APPROVED)'일 때만 배송을 만들었다. 일부만 승인하면 '부분 처리(PARTIAL)'라 배송이 없었다. 그 직후 AI 입고 대기로 바꾸는 코드(`markAiInboundWaiting`)는 배송을 찾다 실패했다.
* 본사 구매 발주는 물건이 협력사에서 본사 창고로 **들어오는** 흐름이다. 그런데 매장 배송처럼 배송 상태만 바꾸고 끝나, 본사 재고를 늘리는 단계가 없었다.

### 🛠️ 해결 방법 (Solution)

* 상세 화면은 승인·부분 처리·완료 상태일 때만 배송을 묻고, 없어도 알림을 띄우지 않는다(`silent`).
* `DeliveryService.startHqInbound`: 품목 결정이 끝나면 승인 품목이 하나라도 있을 때 협력사 → 본사 중앙창고 배송을 만들고 '배송 중'으로 둔다. 금액은 승인한 품목 합계로 바꾼다.
* `HqInboundService.receive` ([입고 완료]): 배송을 잠근 뒤 이미 입고했는지 확인한다. 승인 품목을 상품 id 순으로 잠가 본사 재고를 늘리고 입고 이력("협력사 입고")을 남긴 뒤, 발주를 완료로 바꾼다. [배송 관리]의 '배송 완료'도 본사 구매 발주면 이 입고로 처리하고, 배송 상태만 바꾸는 길은 막았다.
* 화면: AI 제안 품목마다 고르기 칸을 두었다. [선택한 N건 승인]은 고른 품목을 승인하고 나머지를 반려한다. 상세에 "본사 창고 입고" 카드와 [입고 완료] 버튼을 두었다.

회귀 테스트: `HqInboundFlowTest` 2개(일부 승인 → 입고 배송 생성 → 입고 시 승인 수량만 재고 반영, 두 번 입고·배송만 완료 막기). 배송을 승인 완료일 때만 만들도록 되돌리면 2개 모두 실패하는 것을 확인했다.

### 💡 성과 및 깨달음 (Insight)

* 같은 '배송'이라도 나가는 물건(매장 발주)과 들어오는 물건(본사 구매)은 끝나는 지점이 다르다. 들어오는 쪽은 재고가 늘어야 끝난 것이다.
* "없을 수도 있는" 조회는 화면이 언제 부를지부터 정한다. 공통 오류 알림에 맡기면 정상 상태도 오류처럼 보인다.

---

## 5.8 삭제·승인 버튼을 눌러도 아무 일도 일어나지 않던 문제 — 브라우저 기본 확인 창이 막힘

### 📌 문제 현상 (Issue)

여러 화면에서 삭제·승인·반려·취소·로그아웃 버튼을 눌러도 아무 반응이 없었다. 오류 알림도, 서버 요청도 없었다. 데스크톱 크롬에서는 되는데 앱 안 브라우저와 홈 화면에 설치한 앱(PWA)에서는 안 됐다.

### 🔍 원인 분석 (Cause)

* 버튼 대부분이 서버를 부르기 전에 브라우저 기본 확인 창으로 물었다: `if (!window.confirm('삭제할까요?')) return;`
* 앱 안 브라우저(웹뷰)·설치한 앱·일부 브라우저는 `window.confirm`·`prompt`·`alert` 창을 띄우지 않고 바로 `false`(취소)를 돌려준다.
* 그래서 코드는 "사용자가 취소했다"고 보고 조용히 끝났다. 오류가 아니라서 콘솔에도 아무것도 남지 않았다.

### 🛠️ 해결 방법 (Solution)

* 화면 안에 그리는 확인·입력·알림 창을 만들었다: `utils/dialog.js`(`confirmDialog`·`promptDialog`·`alertDialog`) + `components/common/DialogHost.jsx`(App에 한 번만 둔다, Esc로 닫기).
* 19개 화면의 `window.confirm`·`prompt`·`alert`를 모두 바꿨다.
  ```jsx
  // 이전
  if (!window.confirm('로그아웃 하시겠습니까?')) return;
  // 바꾼 뒤
  if (!await confirmDialog('로그아웃 하시겠습니까?')) return;
  ```
* 삭제·반려·취소처럼 되돌리기 어려운 동작은 문구를 보고 빨간 확인 버튼으로 보여 준다.

확인: 커밋 `1c96a95`. 바꾼 뒤 `frontend/src`에서 `window.confirm`·`prompt`·`alert` 호출은 0건(`utils/dialog.js` 설명 주석에만 남음). 화면 테스트 도구가 없어 자동 회귀 테스트는 없다.

### 💡 성과 및 깨달음 (Insight)

* **"버튼이 안 된다"의 원인이 코드가 아니라 실행 환경일 수 있다.** 같은 코드가 브라우저마다 다르게 동작한다. PWA·웹뷰처럼 현장에서 실제로 쓰는 환경에서 확인해야 한다.
* **조용히 실패하는 경로를 의심한다.** 취소와 실패가 같은 모양(`false`)이면 로그도 오류도 없이 끝난다.
* 화면 테스트 도구(예: Playwright)로 주요 버튼을 눌러 보는 테스트를 두면 같은 문제를 다시 잡을 수 있다 (아직 없음).

---

## 5.9 휴직·퇴사·가입 승인 대기 계정이 로그인하면 "비밀번호가 틀렸다"로 나오고 실패 횟수가 늘던 문제 — 감싼 예외

### 📌 문제 현상 (Issue)

이메일 가입을 "본사 승인 후 로그인"으로 바꾸고 확인하던 중, 승인 대기 계정으로 로그인하면 "가입 승인 대기 중입니다"가 아니라 **"이메일 또는 비밀번호가 잘못되었거나, 5회 이상 실패하여 계정이 잠겼습니다"**가 나왔다. 휴직·퇴사 계정도 같았다. 이 경로는 로그인 실패 횟수를 올리므로, 승인을 기다리며 몇 번 로그인해 보면 **계정이 잠길 수 있었다.**

### 🔍 원인 분석 (Cause)

* `CustomUserDetailsService.loadUserByUsername()`은 상태가 재직이 아니면 `DisabledException`(안내 문구 포함)을 던진다.
* 그런데 Spring Security의 `DaoAuthenticationProvider.retrieveUser()`는 사용자 조회 중 난 예외를 **`InternalAuthenticationServiceException`으로 감싸서** 올린다 (`UsernameNotFoundException`만 그대로).
* `AuthLoginController`에는 `catch (DisabledException e)`가 있었지만 감싼 예외라 한 번도 걸리지 않았고, 마지막 `catch (Exception e)`로 가서 "비밀번호 틀림" + `loginFailed()`가 실행됐다.
* 단위 테스트는 인증 관리자를 모의 객체로 바꿔 `DisabledException`을 직접 던지게 해서 통과했다 — 실제 경로와 달랐다.

### 🛠️ 해결 방법 (Solution)

```java
// 이전 — 이 catch는 실제로는 걸리지 않았다
} catch (DisabledException e) { throw new InoutException(ErrorCode.ACCOUNT_DISABLED, e.getMessage()); }
} catch (Exception e) { authService.loginFailed(email); throw UNAUTHORIZED; }

// 바꾼 뒤 — 감싼 예외에서 원래 예외를 꺼낸다
} catch (InternalAuthenticationServiceException e) {
    if (e.getCause() instanceof DisabledException disabled) throw new InoutException(ErrorCode.ACCOUNT_DISABLED, disabled.getMessage());
    if (e.getCause() instanceof LockedException) throw new InoutException(ErrorCode.ACCOUNT_LOCKED);
    throw new InoutException(ErrorCode.UNAUTHORIZED, ...);   // 그 밖은 일반 실패와 같은 문구 (실패 횟수는 올리지 않는다)
}
```

확인: `SignupApprovalFlowTest.loginApi_pendingThenApproved` — **실제 인증 경로**(MockMvc + 전체 컨텍스트)로 승인 대기 로그인 → 403 `ACCOUNT_DISABLED` "가입 승인 대기", 실패 횟수 0 → 승인 뒤 로그인 성공. 뮤테이션 확인: 새 `catch`를 지우면 이 테스트가 실패(403 기대, 401). 앱 안 브라우저에서도 로그인 화면에 "가입 승인 대기 중입니다…"가 뜨는 것을 확인 (수정 기록 41번).

### 🛠️ 이어서 고친 것 — 비밀번호가 틀려도 계정 상태가 보이던 문제

상태를 비밀번호보다 먼저 확인해서, 이메일만 알면 아무 비밀번호나 넣어 "승인 대기·휴직·퇴사"를 볼 수 있었다. 이때는 실패 횟수도 늘지 않았다.

로그인은 **잠김 → 비밀번호 → 재직 상태** 순서로 확인하게 바꿨다 (`SecurityConfig.loginAuthenticationProvider`).

```java
DaoAuthenticationProvider provider = new DaoAuthenticationProvider(accounts::loadAccount); // 계정만 찾는다
provider.setPreAuthenticationChecks(accounts::requireNotLocked);      // 비밀번호 확인 전
provider.setPostAuthenticationChecks(accounts::requireLoginAllowed);  // 비밀번호 확인 후
```

* 상태 예외를 계정 조회 밖에서 던지므로 이제 감싸지지 않는다. 위에서 넣은 "원래 예외를 꺼내는 코드"는 필요 없어져 지웠다.
* 이미 로그인한 사람의 토큰을 확인하는 `loadUserByUsername()`은 전처럼 잠김과 상태를 모두 바로 막는다.

확인: `SignupApprovalFlowTest.loginApi_wrongPassword_hidesStatus` — 비밀번호가 틀리면 승인 대기·휴직·퇴사 계정도 없는 계정과 응답이 같고 실패 횟수가 늘어난다. 상태를 먼저 보던 방식으로 되돌리면 이 테스트가 실패한다.

### 💡 성과 및 깨달음 (Insight)

* **"잡는 칸이 있는데 한 번도 안 걸리는 catch"를 의심한다.** 프레임워크가 예외를 감싸는지 확인하고, 실제 경로로 한 번은 테스트한다.
* **모의 객체 테스트는 "프레임워크가 어떻게 동작하는지"까지 흉내 내지 못한다.** 인증·트랜잭션처럼 프레임워크가 가운데 끼는 곳은 통합 테스트로 확인한다.
* 순서를 바꿀 때는 **무엇이 새로 드러나는지**도 본다. 잠김까지 비밀번호 뒤로 옮기면, 잠긴 계정에 비밀번호를 계속 넣어 맞았는지 알아낼 수 있다.
* 남은 점: 틀린 비밀번호를 5번 넣으면 있는 계정만 "잠김"으로 바뀌어, 가입 여부를 알 수 있는 길이 완전히 없어진 것은 아니다.

---

## 5.10 1시간마다 로그아웃되던 문제 — 만들어 두고 부르지 않은 갱신 API

### 📌 문제 현상 (Issue)
작업 중에도 로그인한 지 1시간이 지나면 로그인 화면으로 튕겼다. "자동 로그인"을 켜도 같았다.

### 🔍 원인 분석 (Cause)
- 서버에는 `POST /api/user/refresh`가 있고 테스트도 통과했지만, 화면 코드 어디에서도 부르지 않았다. 첫 401에서 바로 저장된 로그인을 지웠다.
- "자동 로그인" 체크 칸은 값을 읽는 코드가 없었다. 구글 로그인이 준 refreshToken 쿠키를 읽는 API도 없었다.

### 🛠️ 해결 방법 (Solution)
- `frontend/src/utils/session.js`: 401(`AUTH_401`)이면 한 번만 갱신하고 같은 요청을 다시 보낸다. 갱신이 4xx로 거절되면 로그아웃, 서버에 연결할 수 없으면 로그인은 그대로 둔다.
- `AuthLoginController.refresh`: 쿠키의 refreshToken도 받고, 휴직·퇴사·잠긴 계정은 이어 주지 않는다. 회귀 테스트 `SessionRenewFlowTest`.

### 💡 성과 및 깨달음 (Insight)
- API 테스트가 통과해도 화면이 부르지 않으면 없는 기능이다. 서버와 화면을 이어서 한 번은 확인한다.
- 다시 보내는 것은 서버가 처리하지 않은 것이 분명한 실패(보안 필터의 401)에만 한다.

---

## 5.11 일부 품목만 승인한 발주에 배송이 만들어지지 않던 문제 — 가짜 객체가 가린 버그

### 📌 문제 현상 (Issue)
본사가 발주의 품목 3개 중 2개를 승인하고 1개를 반려하면, 승인한 2개는 본사 재고에서 빠지고 반려한 금액도 환불됐다. 그런데 [배송 · 운송장]에는 배송이 없어 매장으로 보낼 수 없었다.

### 🔍 원인 분석 (Cause)
`OrderAdmService.updateOrderStatus`는 모든 품목이 정해지면 배송 만들기를 불렀다. 그러나 `DeliveryService.createDeliveryIfAbsentForCompletedOrder`는 발주 상태가 전부 승인(`APPROVED`)일 때만 만들고, 일부 승인(`PARTIAL`)이면 조용히 끝났다.
테스트에서는 배송 서비스를 가짜 객체로 바꿔 "불렀는지"만 확인해서 드러나지 않았다. 본사 입고 발주에서 같은 원인의 버그(5.7)를 고쳤을 때 매장 발주 쪽은 확인하지 않았다.

### 🛠️ 해결 방법 (Solution)
`OrderRequest.isPartialDecided()`(일부 승인이고, 대기·처리 전 품목이 없고, 승인한 품목이 하나 이상)를 두고, 이때도 배송을 만든다. 대기로 둔 품목이 남아 있으면 다 정해질 때까지 기다린다.
회귀 테스트는 실제 저장소를 쓰는 `DeliveryServiceTest.createDelivery_partialOrder`.

### 💡 성과 및 깨달음 (Insight)
"불렀다"와 "됐다"는 다르다. 조건에 맞지 않으면 조용히 끝나는 메서드는 부르는 쪽의 테스트로 지킬 수 없고, 결과(배송이 생겼는지)를 확인해야 한다. 같은 원인을 한 곳에서 고쳤으면 짝이 되는 곳도 찾아본다.

---

## 5.12 겹친 실사표를 둘 다 승인하면 같은 차이가 두 번 반영되던 문제

### 📌 문제 현상 (Issue)
기록 5개, 실제 3개인 상품이 실사표 두 장에 올라 있으면, 둘 다 승인했을 때 재고가 3이 아니라 1이 됐다. 전체 실사를 추가하면 매일 실사와 늘 겹쳐 자주 생길 문제였다.

### 🔍 원인 분석 (Cause)
승인은 "센 수량 - 실사표를 만들 때 기록"을 지금 재고에 더한다. 만든 뒤의 수령·사용을 지키려는 설계인데, 그사이 **다른 실사가 기록을 고친 것**도 수령·사용처럼 다뤄 같은 차이를 한 번 더 뺐다.

### 🛠️ 해결 방법 (Solution)
- `StockCountService.approve`: 이 실사표를 만든 뒤 다른 실사로 고친 수량의 합(이력의 `COUNT`)을 빼고 반영한다. 점주 화면의 "승인 후" 수량도 같은 식을 쓴다.
- 이력은 재고 행을 모두 잠근 뒤에 읽고, 승인 트랜잭션은 `READ_COMMITTED`로 둔다. MySQL 기본값에서는 잠금을 기다리는 동안 끝난 다른 승인이 보이지 않는다.
- 예전 실사표를 늦게 승인해도 최근 숫자가 되돌아가지 않게, 더 나중에 낸 실사로 이미 반영된 상품은 건너뛴다 (`approve_olderSheetLater_skipsNewerCounted`).
- 회귀 테스트 `StockCountServiceTest.approve_overlappingSheets_*`. H2로 순서대로 승인하는 경우만 확인했고, MySQL에서 정확히 동시에 승인하는 경우는 확인 안 함.

### 💡 성과 및 깨달음 (Insight)
차이를 더하는 방식은 "그 차이를 나만 고친다"는 전제가 있다. 같은 대상을 고치는 길을 하나 더 만들 때는 두 길이 겹치면 어떻게 되는지 먼저 본다.

---

## 5.13 제출 시각이 같은 실사표는 어느 쪽이 더 최근인지 정해지지 않던 문제

### 📌 문제 현상 (Issue)
`StockCountServiceTest.approve_olderSheetLater_skipsNewerCounted`가 전체 테스트에서 가끔 실패했다.

### 🔍 원인 분석 (Cause)
"더 나중에 낸 실사"를 `submittedAt > 기준 시각`으로만 찾았다. 빠르게 이어 제출하면 두 시각이 같게 찍혀 둘 다 "더 나중"이 아니게 된다. 실제 매장에서는 드물지만, 생기면 예전 숫자로 되돌아간다.

### 🛠️ 해결 방법 (Solution)
- 시각이 같으면 나중에 만든(ID가 큰) 실사표를 더 최근으로 본다. `StockCountSheetRepository`의 두 조회가 같은 기준을 쓴다.
- 회귀 테스트 `approve_sameSubmittedAt_laterSheetIsNewer`: 시각을 일부러 같게 만든다. 고치기 전에는 실패, 고친 뒤 통과.

### 💡 성과 및 깨달음 (Insight)
시각만으로 순서를 정하지 않는다. 가끔 실패하는 테스트는 다시 돌려 넘기지 말고 원인을 찾는다.

---

## 5.14 새 요청이 20건 쌓이면 오래된 미처리 요청이 보이지 않던 문제

### 📌 문제 현상 (Issue)
[매장 수정 요청]의 "처리 안 된 것만"이 최근 20건 안에서만 골랐다. 그보다 오래된 미처리 요청은 목록에도 대시보드 숫자에도 나오지 않았다. 매장·종류로 나눠 보기를 넣으려다 코드를 읽고 찾았다.

### 🔍 원인 분석 (Cause)
서버는 최근 20건씩 쪽을 나눠 주는데, 화면은 첫 쪽만 받아 그 안에서 걸렀고 다음 쪽으로 가는 길도 없었다. 데모 데이터가 적어 드러나지 않았다.

### 🛠️ 해결 방법 (Solution)
- 처리 안 된 것만(`openOnly`)·매장·종류를 서버 쿼리에서 거르고, 화면에 쪽 번호를 두었다.
- 대시보드 숫자는 목록이 아니라 건수 조회(`/inbox/counts`)로 센다.
- 회귀 테스트 `ChangeRequestServiceTest.adminInbox_splitsByStoreAndIssueType`, `ownerInbox_ignoresStoreFilter`.

### 💡 성과 및 깨달음 (Insight)
쪽을 나눠 받은 목록을 화면에서 다시 거르면 안 된다. 거르는 일은 쪽을 나누기 전에 해야 한다.

---

## 5.15 다른 실사를 승인하는 도중에 만든 실사표가 같은 차이를 두 번 빼던 문제

### 📌 문제 현상 (Issue)
`StockCountServiceTest.approve_oldAndNewAtOnce_noDeadlock`이 전체 테스트에서 가끔 실패했다(기대 3, 실제 2). 1,500번 반복하면 442번 실패했다.

### 🔍 원인 분석 (Cause)
5.12에서 "실사표를 만든 뒤 다른 실사로 고친 수량"을 이력의 **시각**(`createdAt > 실사표를 만든 시각`)으로 찾았다. 시각은 두 경우에 틀린다.
- 시각이 같게 찍힘: 실패한 442번 모두 이 경우였다. 이 PC의 시계는 1~16ms씩 건너뛴다.
- 승인 도중에 실사표를 만듦: 이력 시각은 승인이 끝나기 전에 찍힌다. 그 사이에 만든 실사표는 승인 전 수량을 담고도 이력보다 늦은 시각을 갖는다. 시각이 달라도 틀리고, 실제 MySQL에서도 재고가 두 번 빠진다.

잠금 순서와 승인의 `READ_COMMITTED`, 잠근 뒤 `refresh`는 문제가 없었다.

### 🛠️ 해결 방법 (Solution)
- 실사표 줄에 그때까지의 마지막 실사 이력 번호(`stock_count_line.last_count_history_id`)를 적고, 그보다 뒤의 이력만 뺀다. 실사 이력은 재고 행을 잠근 채 적으므로 같은 재고 안에서는 번호 순서가 끝난 순서다.
- 수량과 이력 번호를 같은 순간의 값으로 읽도록 실사표 만들기를 `REPEATABLE_READ`로 둔다.
- 칼럼이 생기기 전 실사표는 번호가 없어 예전처럼 시각으로 비교한다.
- 회귀 테스트 5개(`StockCountServiceTest`), 뮤테이션 4건 모두 잡힘. 1,500번 반복은 H2와 임시 MySQL 5.7.41에서 모두 0번 실패. MySQL 8은 확인 안 함.

### 💡 성과 및 깨달음 (Insight)
"이 시각 뒤에 생긴 것"은 "내가 아직 보지 못한 것"과 다르다. 이미 반영된 것을 가릴 때는 시각이 아니라, 값을 읽을 때 함께 본 번호로 비교한다.

---

## 5.16 본사가 화면을 열어 둔 사이 점주가 바꾼 수량을 보지 못하고 승인하던 문제

### 📌 문제 현상 (Issue)
점주가 결제한 발주의 수량을 바꿀 수 있게 되면서(수정 기록 112번), 본사가 2개·2개로 본 발주를 3개·1개로 승인할 수 있었다. 본사 재고가 본 적 없는 수량만큼 빠진다.

### 🔍 원인 분석 (Cause)
두 처리 모두 발주 행을 잠그고 상태를 다시 본다. 하지만 점주의 변경이 끝난 뒤에도 상태는 '본사 승인 대기' 그대로이고, 승인은 새 트랜잭션에서 최신 수량을 읽는다. 잠금과 `@Version`에 걸릴 것이 없다. 서버는 본사가 어떤 수량을 보고 눌렀는지 모른다.

같은 코드에서 하나 더 찾았다. 전체 반려는 잠근 뒤 승인 대기가 아니면 환불만 건너뛰고 상태는 '반려'로 바꿨다. 다른 관리자의 승인이 먼저 끝나면 재고는 빠졌는데 환불 없이 반려로 남는다.

### 🛠️ 해결 방법 (Solution)
- 목록과 상세가 품목 번호와 수량을 적은 값(`quantityKey`)을 내려 주고, 승인·반려·품목 처리·일괄 승인이 돌려보낸다. 잠근 뒤 지금 값과 다르면 `ORDER_CHANGED`(409)로 멈추고 화면은 다시 불러온다. 값이 없어도 멈춘다.
- 재고 확인보다 먼저 비교한다. 늘어난 수량 때문에 본사가 보지 못한 채 자동 반려되지 않게 한다.
- 전체 반려는 잠근 뒤 승인 대기가 아니면 멈춘다.
- 회귀 테스트 3개(`OrderApprovalPartialStockTest`), 검사를 빼거나 약하게 바꾼 6가지 모두 잡힘.

### 💡 성과 및 깨달음 (Insight)
잠금은 동시에 바꾸는 것을 막고, 예전 화면을 보고 누르는 것은 막지 못한다. 사람이 보고 정하는 처리라면 본 값을 함께 받아 비교한다. 합계 금액은 서로 다른 변경이 같은 값이 될 수 있어 기준으로 쓰지 않는다.

---

## 5.17 대시보드가 오류 없이 틀린 숫자를 보여 주던 문제

### 📌 문제 현상 (Issue)
- 직원의 "매장 재고 상태"가 우리 매장 14품목이 아니라 본사 64품목의 상태였다.
- 본사의 "금일 신규 발주"는 3건인데 "금일 주문액"은 0원이었다.
- 직원이 취소한 발주가 '진행 중'에, 승인만 되고 아직 오지 않은 발주가 '완료'에 들어갔다.
- 서버 요청이 실패해도 할 일이 "0건"으로 나왔고, [새로고침]을 눌러도 할 일 카드는 그대로였다.

### 🔍 원인 분석 (Cause)
- 매장 재고 표(`StoreStock`)를 나중에 만들면서 대시보드 쿼리는 본사 상품(`Item`)을 세는 그대로 두었다.
- 같은 '오늘 발주'를 건수는 "기안이 아닌 것", 금액은 "결제되고 살아 있는 것"으로 따로 세었다.
- '진행 중'을 전체에서 완료와 반려를 빼서 구했고, 취소를 빼지 않았다.
- 화면이 실패를 빈 목록으로 바꿔 세었고, 할 일 카드는 처음 한 번만 불러왔다.

### 🛠️ 해결 방법 (Solution)
- 직원 재고는 소속 매장의 `StoreStock`과 `StoreStockHistory`로 센다.
- '본사에 보낸 발주' 상태를 `OrderStatus.SENT_TO_HQ` 한 곳에 두고 건수와 금액이 함께 쓴다.
- 배송이 도착한 발주를 '도착'으로 세고, 전체 = 진행 중 + 도착 + 반려·취소가 되게 했다.
- 할 일 숫자는 5분 저장하는 집계에서 빼고 매번 센다. 못 불러온 값은 `-`로 보이고, [새로고침]이 카드도 다시 부른다.
- 회귀 테스트 `DashboardFlowTest` 5개. 쿼리·계산을 틀리게 바꾼 8가지 모두 잡힘.

### 💡 성과 및 깨달음 (Insight)
집계가 틀려도 예외는 나지 않는다. 대시보드는 카드의 숫자와 눌러서 나오는 목록을 맞춰 봐야 한다. 나눠 보여 주는 숫자는 더하면 전체가 되는지 테스트한다.

---

## 5.18 본사 그래프 합계가 틀리고, 테스트를 돌리면 개발 화면 숫자가 바뀌던 문제

### 📌 문제 현상 (Issue)
- 월별 발주 금액에 본사가 공장·협력사에 낸 입고 요청 금액이 더해졌고, 매장 순위에 기안·취소·반려한 발주가 들어갔다. AI 리포트도 같은 숫자를 썼다.
- 본사 대시보드의 [AI 입고 초안]이 DB를 바꾸지 않았는데 0이 되었다가 9가 되었다.

### 🔍 원인 분석 (Cause)
- 매장 발주와 입고 요청이 같은 표(`OrderRequest`)에 있는데 그래프 조회에는 구분 조건(`orderType`)과 상태 조건이 빠져 있었다.
- 테스트는 DB만 H2로 나누고 Redis는 개발 앱과 같은 0번 칸을 썼다. 테스트가 저장한 집계를 개발 화면이 최대 5분 동안 읽었다. 저장된 값을 지우고 테스트만 돌리자 같은 키에 테스트 숫자가 생겨 확인됐다.

### 🛠️ 해결 방법 (Solution)
- 그래프 조회가 `OrderStatus.SENT_TO_HQ`만 세고 입고 요청(`HQ_PURCHASE`)을 뺀다. 많이 나간 상품에서는 재고 조정을 뺀다.
- 테스트 설정에 `spring.data.redis.database=15`를 넣어 칸을 나눴다.
- `DashboardFlowTest` 9개. 조회·계산을 틀리게 바꾼 10가지 모두 잡힘.

### 💡 성과 및 깨달음 (Insight)
한 표에 종류를 추가하면 그 표를 세는 조회를 모두 다시 봐야 한다. 테스트 환경은 DB뿐 아니라 캐시까지 나눠야 한다.

---

## 5.19 문의를 열어 보기만 해도 '답변 대기'에서 빠지고, 점주는 답변할 수 없던 문제

### 📌 문제 현상 (Issue)
- 본사가 문의를 열기만 해도 '답변 대기' 숫자가 줄었다. 직원이 점주에게 보낸 문의까지 세었다.
- 점주가 직원 문의에 답하면 403이 났다. 반대로 직원은 문의 번호만 알면 남의 문의에 글을 쓸 수 있었다.

### 🔍 원인 분석 (Cause)
- '답변 대기'가 답변이 아니라 읽음 여부(`isRead = false`)를 세었다. 댓글에는 답변인지 구분하는 값이 없었다.
- 댓글 API 권한 목록에 OWNER가 빠져 있었고, 권한 테스트도 403을 정답으로 적어 두었다. 쓸 때 그 문의를 볼 수 있는 사람인지 확인하지 않았다.

### 🛠️ 해결 방법 (Solution)
- 문의를 받은 쪽이 쓴 글만 `InquiryComment.answer = true`로 저장하고, 본사로 온 문의 중 답변이 없는 것을 `NOT EXISTS`로 센다. 예전 댓글은 `InquiryAnswerBackfillRunner`가 채운다.
- 작성자, 본사, 같은 매장 점주만 글을 쓸 수 있게 했다.
- 새 확인이 데모 데이터 생성에서 막힌 것은, 한 트랜잭션에서 역할을 따로 저장해 메모리의 `userRoles`가 비어 있었기 때문이다. 저장할 때 목록에도 넣었다.

### 💡 성과 및 깨달음 (Insight)
숫자의 이름과 실제로 세는 값이 같은지 확인한다. 테스트가 통과한다고 규칙이 맞는 것은 아니며, 테스트에 적힌 정답도 요구와 비교해야 한다.

---

## 5.20 질문한 직원에게 AI 답변 초안이 전달되고, AI 오류 문장이 초안으로 저장되던 문제

### 📌 문제 현상 (Issue)
- 문의 상세 응답에 `aiDraftAnswer`가 누구에게나 들어 있어, 질문한 직원이 답변 전에 초안을 읽을 수 있었다.
- AI 답을 읽지 못하면 "AI 답변 생성 중 오류가 발생했습니다"가 초안으로 저장됐고, 다시 만들 수 없었다(409).

### 🔍 원인 분석 (Cause)
- 본사 화면에만 초안 칸을 두고 응답에서는 나누지 않았다.
- 실패해도 예외를 던지지 않고 안내 문장을 정상 결과처럼 돌려주었다.

### 🛠️ 해결 방법 (Solution)
- `Inquiry.isReceivedBy`로 답할 사람인지 정하고, 그 사람에게만 초안과 분류를 보낸다.
- 초안을 꺼내지 못하면 `AI_PARSE_ERROR`로 알리고 저장하지 않는다. 생각 토큰을 끄고 JSON으로만 받아 잘리는 일을 줄였다.
- 테스트: `InquiryServiceTest.aiDraftOnlyForReceiver`, `AiCsServiceTest`.

### 💡 성과 및 깨달음 (Insight)
화면에 없는 값도 응답에 있으면 공개된 것이다. 실패 안내를 정상 값과 같은 칸에 저장하면 실패했는지 알 수 없게 된다.

---

## 5.21 점주가 직원 문의의 글은 보는데 첨부파일은 받지 못하던 문제

### 📌 문제 현상 (Issue)
- 점주 화면의 직원 문의 상세에 [다운로드] 버튼이 있지만, 서버가 403을 주었다.

### 🔍 원인 분석 (Cause)
- 상세 조회는 작성자·같은 매장 점주·본사를 허용하고, 다운로드는 작성자·본사만 허용했다. 같은 규칙을 두 메서드에 따로 적어 한쪽만 바뀌었다.

### 🛠️ 해결 방법 (Solution)
- `InquiryService.findReadable` 한 곳에서 확인하고, 상세 조회와 다운로드가 함께 쓴다.
- 테스트: `InquiryServiceTest.fileForReader`.

### 💡 성과 및 깨달음 (Insight)
빠진 조건을 한 줄 더 적으면 다음에 또 어긋난다. 글에 딸린 파일은 글의 권한을 그대로 따르게 한다.

---

## 5.22 문의를 지워도 첨부파일이 서버에 남던 문제

### 📌 문제 현상 (Issue)
- 문의를 지우면 글은 사라지지만 `uploads/inquiries`의 파일은 계속 남았다.

### 🔍 원인 분석 (Cause)
- `deleteInquiry`가 DB의 글만 지웠다.

### 🛠️ 해결 방법 (Solution)
- 커밋된 뒤(`afterCommit`) 파일을 지운다. 먼저 지우면 글 삭제가 취소됐을 때 파일만 없어진다.
- 파일을 못 지우면 로그만 남긴다. 글은 이미 지워졌다.
- 테스트: `InquiryServiceTest.deleteFileAfterCommit`.

### 💡 성과 및 깨달음 (Insight)
트랜잭션은 파일을 되돌려 주지 않는다. 되돌릴 수 없는 일은 커밋된 뒤에 한다.

## 5.23 데모 데이터의 본사 재고 이력에서 '처리 후' 숫자가 날짜 순서로 이어지지 않던 문제

### 📌 문제 현상 (Issue)
- 본사 상품 상세 › 최근 이력을 날짜 순으로 보면 '처리 후' 재고가 오르내렸다. 바닐라 시럽 1L: 11.25 18:18 사용 −9 → 90, 바로 뒤 11.25 19:38 사용 −4 → 155.
- 데모가 만든 이력만 그렇고, 앱에서 직접 승인한 이력(12.02 이후)은 바르게 이어졌다.

### 🔍 원인 분석 (Cause)
- `DemoDataGenerator.createOrders`는 매장 하나의 발주(20일 전 ~ 오늘)를 다 만들고 다음 매장으로 넘어간다. '처리 후' 재고는 만든 순간의 `item.getCurrentStock()`이다.
- 그 뒤 승인 시각을 계획한 날짜로 옮긴다. 그래서 1번 매장의 2일 전 승인이 5번 매장의 12일 전 승인보다 먼저 만들어져, 더 높은 '처리 후' 값을 갖는다. 만든 순서(이력 번호)로는 맞고 날짜 순으로는 틀렸다.

### 🛠️ 해결 방법 (Solution)
- 승인 출고 이력을 목록(`hqUsages`)에 모아 두고, `settleHqStock`에서 상품마다 날짜 순으로 정렬해 첫 입고 수량부터 빼 가며 '처리 후' 재고를 다시 매긴다(`restackUsageResults`).
- 예전에는 여유분(`excess`)만큼 모든 사용 이력에서 일괄로 빼던 UPDATE가 있었는데, 다시 매기는 값에 이미 반영되어 지웠다.
- 데모 데이터를 다시 만들어야 적용된다. 이미 만든 DB의 이력은 그대로다.

### 💡 성과 및 깨달음 (Insight)
날짜를 나중에 옮기는 데이터는 "만든 순서 = 시간 순서"가 깨진다. 앞의 값에 기대는 칸(잔액·재고 누계)은 날짜를 정한 뒤 다시 계산한다.

---

## 5.24 설명 문구를 바꾸면 예치금 거래 상세가 '본사 직접 지급'이라고 틀리게 보여 주던 문제

### 📌 문제 현상 (Issue)
- 예치금 거래 상세는 설명 글("예치금 충전 요청 승인 (요청번호: 190)", "발주 #2513")을 읽어 원래 건을 찾았다. 문구를 "신청 #190 승인"처럼 다듬으면 원래 건을 못 찾았다.
- 못 찾으면 오류 없이 "본사가 충전 신청 없이 직접 지급했습니다", "본사가 발주와 상관없이 직접 환불했습니다"로 나왔다. 보는 사람은 틀린 내용을 사실로 믿게 된다.
- 한 줄 요약("반려해 환불", "수량을 줄여 환불")도 설명 글의 단어로 정했다.

### 🔍 원인 분석 (Cause)
- 설명 글 한 칸이 사람이 읽는 글과 프로그램이 원래 건을 찾는 열쇠, 두 가지 일을 함께 했다. 글을 만드는 곳(서비스 8곳)과 읽는 곳(상세 서비스의 정규식)이 따로 있어, 문구를 바꿔도 컴파일 에러가 나지 않았다.
- "번호를 못 읽음"과 "정말 원래 건이 없음(직접 지급)"을 구분하지 않고 둘 다 직접 지급으로 보여 줬다.

### 🛠️ 해결 방법 (Solution)
- 거래 내역에 원래 건 칸 두 개를 더했다: `source_type`(충전 신청·카드 결제·카드 취소·발주 결제·수량 변경·취소·반려·재고 부족·품목 반려·배송 신고·직접 지급·모름), `source_id`. `related_order_id`는 같은 발주의 거래를 모으는 데 그대로 쓴다.
- 거래를 남기는 `DepositService`의 모든 메서드가 원래 건(`DepositSource`)을 필수로 받는다. 원래 건 없이 남기던 메서드는 지웠다. 새 코드가 빠뜨리면 컴파일이 안 된다.
- 상세는 이 칸만 본다. 설명 글은 화면에 그대로 보여 줄 뿐 읽지 않는다. 원래 건을 모르면 "원래 건 정보가 남아 있지 않은 기록"이라고 안내한다.
- 칸이 생기기 전 기록은 시작할 때 `DepositHistorySourceRunner`가 한 번 채운다(`LegacyDepositSourceBackfill`). 예전 설명 형식을 읽는 코드는 이 클래스에만 있고, 그때 형식으로 고정한다. 번호가 있는데 그 건이 없거나, 번호가 없는 예전 재고 부족 환불처럼 어느 발주인지 모르면 `UNKNOWN`으로 적는다.
- 운영 DB는 `validate`라 칸을 먼저 만들어야 새 앱이 뜬다(DEPLOY.md 3.7).
- 회귀 테스트: `DepositHistoryDetailServiceTest`(설명 문구를 모두 바꿔도 상세가 같음, 원래 건을 모르면 직접 지급이라고 하지 않음), `LegacyDepositSourceBackfillTest`(예전 형식 20가지). 모름을 직접 지급으로 되돌리거나, 번호 없는 재고 부족 환불을 직접 환불로 채우게 바꾸면 각각 실패하는 것을 확인했다.

### 💡 성과 및 깨달음 (Insight)
- 사람이 읽는 글과 프로그램이 쓰는 번호를 한 칸에 두면, 문구 하나 다듬는 일이 기능 고장이 된다. 연결은 칸으로 두고 글은 보여 주기만 한다.
- 찾지 못했을 때 그럴듯한 기본값을 보여 주는 것이 오류보다 위험하다. "모름"을 따로 둔다.

---

## 5.25 운영 MySQL에서 예치금 '요청자 채우기'가 시작할 때마다 건너뛰어지던 문제

### 📌 문제 현상 (Issue)
- 로컬 Docker에서 운영 설정(`prod`)으로 앱을 켜니 `[예치금] 요청자 채우기 스킵: … Illegal mix of collations (utf8mb4_unicode_ci,IMPLICIT), (utf8mb4_0900_ai_ci,IMPLICIT) … for operation 'like'`가 남았다.
- 앱은 정상으로 떴지만 `DepositRequesterBackfillRunner`의 쿼리 전체가 실패해, 요청자를 저장하기 전에 생긴 예치금 거래에 요청한 직원·점주가 채워지지 않았다. 기록이 0건이어도 실패했다.
- 개발 MySQL(표가 `utf8_general_ci`)과 테스트용 H2에서는 나지 않아 운영 설정에서 처음 드러났다.

### 🔍 원인 분석 (Cause)
- 충전 거래의 신청 번호를 설명 글에서 찾았다: `h.description LIKE CONCAT('예치금 충전 요청 승인 (요청번호: ', CAST(c.id AS string), ')%')`.
- Docker MySQL은 표를 `utf8mb4_unicode_ci`(`docker-compose.yml`의 `--collation-server`)로 만들고, JDBC 연결은 MySQL 8 기본값 `utf8mb4_0900_ai_ci`를 쓴다. `CAST(…)`의 결과는 연결의 정렬 방식을 갖고 강도가 표의 칸과 같아(IMPLICIT), MySQL이 어느 쪽으로 비교할지 정하지 못해 오류를 낸다.
- 이름 검색 같은 `LIKE CONCAT('%', :keyword, '%')`는 글자 상수·파라미터만 이어 붙여 강도가 낮아(COERCIBLE) 표의 정렬 방식을 따르므로 괜찮다. MySQL에서 `SET NAMES utf8mb4 COLLATE utf8mb4_0900_ai_ci` 뒤 두 쿼리를 직접 돌려 확인했다.

### 🛠️ 해결 방법 (Solution)
- 설명 글 대신 5.24에서 만든 원래 건 칸으로 찾는다: `h.sourceType = CHARGE_REQUEST AND c.id = h.sourceId`. 글자 비교가 없어 정렬 방식과 상관없다.
- 원래 건 칸은 `DepositHistorySourceRunner`(`@Order(59)`)가 먼저 채우므로 요청자 채우기는 그 뒤(`@Order(60)`)로 옮겼다.
- 회귀 테스트: `DepositChargeFlowTest.backfill_fillsOldHistories`가 설명 글을 모두 다른 문구로 바꾼 뒤 채우기를 돌려, 충전 요청자가 직원·점주로 채워지는지 본다. 예전 쿼리로 되돌리면 실패하는 것을 확인했다. H2는 정렬 방식 오류를 재현하지 못해 "설명 글에 기대지 않는다"로 확인한다.
- 다시 빌드한 Docker 백엔드에서 경고가 사라진 것을 확인했다.

### 💡 성과 및 깨달음 (Insight)
- 테스트용 DB와 개발 DB는 운영 DB와 정렬 방식까지 같지는 않다. 시작할 때 도는 작업은 실패해도 앱이 뜨게 해 두었기 때문에, 경고 로그를 보지 않으면 놓친다. 배포 전에 운영 설정으로 한 번 켜 보고 경고를 읽는다.
- 5.24와 같은 교훈: 설명 글을 읽어 판단하면 문구뿐 아니라 DB 설정에도 흔들린다.

---

## 5.26 AI·결제·파일 오류(500번대)가 로그에서 정상 거절처럼 보이고, 원인이 사라지던 문제

### 📌 문제 현상 (Issue)
- 엑셀 만들기·운송장 발급·AI 분석·사진 저장이 실패하면 화면에는 500번대 오류가 나갔지만, 로그에는 `업무 거절: EXCEL_ERROR` 같은 INFO 한 줄만 남았다. 예치금 부족 같은 정상 거절과 구별되지 않았고, 오류 전용 로그 파일(`inout-error.log`)에도 들어가지 않았다.
- 그중 여러 곳은 왜 실패했는지(원래 예외)도 남지 않았다.

### 🔍 원인 분석 (Cause)
- 코드가 이름을 붙여 던지는 500번대 오류도 `InoutException`이라, 업무 거절을 남기는 `handleInoutException`으로 갔다. 예상하지 못한 오류만 ERROR로 남기는 `handleGlobalException`을 거치지 않았다.
- `InoutException`에 원래 예외를 담는 자리가 없어, `catch (IOException e) { throw new InoutException(ErrorCode.EXCEL_ERROR); }`처럼 바꿔 던지면 `e`가 버려졌다. 500번대를 던지는 곳 가운데 바로 앞에서 오류 로그를 남기지 않는 곳이 25곳이었다.

### 🛠️ 해결 방법 (Solution)
- `handleInoutException`에서 상태로 나눈다: 500은 `서버 오류: 코드`를 ERROR로, 502·503·504는 `외부 서비스·설정 문제: 코드`를 WARN으로, 400번대는 그대로 `업무 거절` INFO. 500과 원인이 있는 경우는 스택 트레이스를 함께 남기고, 설정이 빠진 경우처럼 원인이 없는 502~504는 한 줄만 남긴다.
- `InoutException(ErrorCode, Throwable)`, `(ErrorCode, String, Throwable)` 생성자를 만들고, 예외를 잡아 바꿔 던지는 26곳에서 원인을 넘긴다.
- 회귀 테스트: `GlobalExceptionHandlerServerErrorLogTest`. 500번대 분기를 끄면 3개, 생성자에서 원인을 버리면 2개가 실패하는 것을 확인했다.

### 💡 성과 및 깨달음 (Insight)
- 예외 종류(업무 예외인가)가 아니라 **응답 상태**(누구 쪽 문제인가)로 로그 수준을 정해야 한다. 같은 `InoutException`이라도 400번대는 사용자 쪽, 500번대는 서버 쪽 문제다.
- 예외를 바꿔 던질 때는 원인을 넘긴다. 넘기지 않으면 로그에 남는 것은 "실패했다"뿐이다.

---

## 5.27 재고 부족·품절 알림 캐시가 한 번도 동작하지 않던 문제

### 📌 문제 현상 (Issue)
- 본사 화면의 재고 부족·품절 알림을 열 때마다 로그에 캐시 읽기 경고가 남았다. 화면에는 알림이 정상으로 보였다.
- 3분 동안 Redis에서 주려고 만든 캐시가 매번 Redis 읽기 실패 → DB 조회로 이어져, 캐시가 없는 것보다 한 번 더 일하고 있었다.

### 🔍 원인 분석 (Cause)
- 캐시 값 `StockAdminResponse`에 빈 생성자가 없었다(`@AllArgsConstructor`만). 캐시용 `ObjectMapper`(RedisConfig)는 직접 만든 것이라 매개변수 이름으로 객체를 만드는 모듈도 없어, JSON을 객체로 되돌리지 못했다 (`Cannot construct instance … no Creators`).
- `ResilientCacheManager`·`LoggingCacheErrorHandler`가 캐시 오류를 삼키고 DB에서 읽게 해 두어 화면에 드러나지 않았다.
- 캐시 테스트(`StockAdmServiceCacheTest`)는 메모리 캐시라 JSON을 거치지 않아 통과했다. 같은 방식의 대시보드 응답은 빈 생성자가 있어 문제가 없었다.

### 🛠️ 해결 방법 (Solution)
- `StockAdminResponse`에 `@NoArgsConstructor`를 붙였다.
- 회귀 테스트 `CacheValueRoundTripTest`: 실제 캐시와 같은 직렬화 도구로 재고 알림·대시보드·매장 목록 값을 저장했다 다시 읽는다. 빈 생성자를 빼면 재고 알림 테스트가 실패하는 것을 확인했다.
- 함께 정리: 채우는 곳이 없던 `STOCK_LIST` 캐시의 상수·설정·비우는 표시 16곳을 지웠다.

### 💡 성과 및 깨달음 (Insight)
- 장애에도 멈추지 않게 실패를 삼키는 장치는 버그도 함께 삼킨다. 삼키는 곳에서는 경고를 남기고, 그 경고를 실제로 읽어야 한다.
- 캐시는 "두 번째 호출은 DB를 안 간다"와 "값을 저장했다 다시 읽을 수 있다"를 따로 확인한다. 메모리 캐시 테스트는 두 번째를 확인하지 못한다.

---

## 5.28 배포 서버에서 모든 업로드 사진이 "사진 없음"으로 보이던 문제

### 📌 문제 현상 (Issue)
- EC2 배포 서버의 모든 화면에서 상품·직원 사진이 "사진 없음"으로 보였다. 로컬에서는 같은 데모 사진이 보였다.

### 🔍 원인 분석 (Cause)
- DB의 `image_url`(`/uploads/demo-…svg`)과 사진 파일은 정상이었다. 그 주소를 로그인한 채 부르면 **nginx가 직접 404**를 돌려줬다.
- nginx는 일반 경로 `location /uploads/`보다 정규식 규칙을 먼저 쓴다. 화면 파일 캐시용 `location ~* \.(?:js|css|png|jpg|jpeg|gif|svg|ico|woff2?)$`가 `.svg/.png/.jpg`로 끝나는 업로드 주소를 가로채 화면 파일 폴더에서 찾다가 404를 냈다.
- 로컬은 nginx 없이 Vite가 백엔드로 넘겨줘서 드러나지 않았다.

### 🛠️ 해결 방법 (Solution)
- `location ^~ /uploads/`, `location ^~ /api/`로 바꿨다. `^~`는 이 경로로 시작하면 정규식을 보지 않게 한다.
- 검증: 배포와 같은 `inout-frontend` 이미지에 설정을 넣고 백엔드만 로컬로 바꿔 띄웠다. 고치기 전 404(nginx) → 고친 뒤 로그인 없이 401(백엔드), 로그인하면 SVG·PNG 모두 200.
- 배포: 화면 이미지(nginx 설정이 들어 있음)를 다시 만들어야 반영된다 (`docker compose build frontend` → `docker compose up -d frontend`).

### 💡 성과 및 깨달음 (Insight)
- 로컬과 배포의 길이 다르면(Vite 프록시 ↔ nginx) 배포에만 나는 문제가 생긴다. 사진·파일처럼 확장자가 있는 백엔드 주소는 nginx 규칙 순서를 따로 확인해야 한다.
- "사진 없음"은 DB → 파일 응답 → 응답을 낸 쪽 순서로 나눠 보면 빨리 좁혀진다.


## 5.29 주소를 잘못 부르면 500 "서버 오류"로 답하고, 알림 개수를 두 번씩 묻던 문제

### 📌 문제 현상 (Issue)
- 배포 서버를 점검하면서 본사 입고 목록(`/api/admin/inbound`)을 `stage` 없이 부르거나 없는 단계 이름을 넣자 **500 `INTERNAL_ERROR`**가 나왔다. 점주의 `/api/change-requests/targets`도 `category` 없이 부르면 같았다. 화면은 항상 값을 붙여 보내므로 사용자는 겪지 않았다.
- 화면을 옮길 때마다(그리고 1분마다) 안 읽은 알림 개수(`/api/notifications/unread-count`)가 **두 번씩** 나갔다. 본사·점주 화면 모두.

### 🔍 원인 분석 (Cause)
- `GlobalExceptionHandler`에 "필요한 값 빠짐·값 형식 틀림·본문 JSON 깨짐·파일 칸 빠짐·요청 방식 틀림"을 처리하는 곳이 없어 마지막 `Exception` 처리로 떨어졌다. 5.26 이후 500은 ERROR로 남기므로, 요청이 잘못된 것뿐인데 진짜 서버 문제처럼 기록됐다.
- 위쪽 메뉴(`TopNav`)는 넓은 화면용과 휴대폰용 버튼 묶음을 둘 다 만들어 두고 화면 크기로 하나를 숨긴다. 알림 종(`NotificationBell`)이 두 개 만들어지고, 각자 서버에 물었다.

### 🛠️ 해결 방법 (Solution)
- ErrorCode에 `BAD_REQUEST_FORMAT`(400), `METHOD_NOT_ALLOWED`(405)를 더하고, 위 다섯 경우를 이 코드로 답하게 했다. 로그는 INFO 한 줄 `잘못된 요청: BAD_REQUEST_FORMAT (stage)`로 **칸 이름만** 남기고 넣은 값은 남기지 않는다.
- 알림 개수는 종이 몇 개든 **한 곳에서만** 묻고, 종들은 그 숫자를 함께 본다. 같은 순간에 겹친 요청은 하나로 합친다.
- 검증: `GlobalExceptionHandlerBadRequestTest` 5개(빠진 값·틀린 형식·깨진 JSON·빠진 파일 칸·틀린 방식). 새 처리를 빼면 5개 모두 실패. 알림은 로컬 점주 화면에서 화면을 옮길 때 요청이 2번 → 1번, 두 종의 숫자가 같은 것을 확인.

### 💡 성과 및 깨달음 (Insight)
- 500을 서버 오류로 크게 남기기 시작하면, "요청이 잘못된 경우"를 400으로 먼저 걸러야 오류 로그가 진짜 문제만 보여 준다.
- 화면 크기에 따라 숨기기만 하는 요소는 숨겨진 쪽도 살아서 일한다. 서버에 묻는 일은 한 곳에 모은다.

---

## 5.30 매달 1일 새벽 거래가 지난달 합계로 들어가던 문제

### 📌 문제 현상 (Issue)
- 테스트 DB를 H2에서 MySQL 8로 옮기자 822개 중 2개가 실패했다. 본사 대시보드의 월별 발주 그래프와 공급 매출의 월별 표에서, 어느 달 1일 0시 거래가 앞 달로 집계됐다.
- 예치금의 이번 달 충전·사용 합계와 AI 인사이트·어시스턴트의 월별 숫자도 같은 방식이었다. 잔액과 재고는 틀어지지 않고 월별 숫자만 어긋난다.

### 🔍 원인 분석 (Cause)
- 접속 주소의 `serverTimezone=UTC` 때문에 시각은 9시간 느린 UTC로 저장된다. 12월 1일 08:00은 DB에 11월 30일 23:00으로 들어간다.
- 자바에서 읽으면 다시 한국 시각이 되지만, 쿼리의 `YEAR()`·`MONTH()`는 저장된 UTC 값에서 달을 뽑는다. 그래서 매달 1일 0~9시 거래가 앞 달로 들어갔다.
- H2는 시각을 바꾸지 않고 그대로 저장해 드러나지 않았다.

### 🛠️ 해결 방법 (Solution)
- 쿼리에서 달을 뽑지 않는다. 달의 시작과 끝을 자바에서 한국 시각으로 정해 `>= from AND < until`로 더한다. 파라미터는 저장할 때와 똑같이 UTC로 바뀌므로 어긋나지 않는다 (`sumStoreOrderAmountByMonth`, `SupplySalesService.months`, `AdminDepositService`).
- 저장 방식을 한국 시각으로 바꾸는 방법은 이미 쌓인 데이터를 모두 9시간씩 옮겨야 해서 택하지 않았다.
- 회귀 테스트: `DashboardFlowTest.admin_monthlyAndStores`, `SupplySalesReportTest.sixMonths`, `DepositHistoryAdminQueryTest.monthStartsAtKoreanMidnight`. 예치금 조회를 `MONTH()`로 비교하던 방식으로 되돌리면 실패하는 것을 확인했다. 앞의 두 테스트는 고치기 전 코드에서 실패했다.

### 💡 성과 및 깨달음 (Insight)
- 시각을 바꿔 저장하는 DB에서는 쿼리 안에서 날짜를 뽑지 않고, 기간의 시작과 끝을 정해 비교한다.
- 테스트 DB가 운영 DB와 다르면 통과한 테스트도 이런 버그를 숨긴다.

---

## 5.31 결제사 응답을 받지 못하면 카드 충전이 '승인 중'에 멈추던 문제

### 📌 문제 현상 (Issue)
- 카드 승인 요청 뒤 결제사 응답을 받지 못하면 충전을 '승인 중'으로 두고, 점주가 결과 화면에서 다시 확인하면 끝나게 해 두었다.
- 점주가 다시 확인하지 않고 창을 닫으면 그대로 멈춘다. 카드에서는 돈이 나갔는데 예치금은 늘지 않은 상태로 남을 수 있었다.

### 🔍 원인 분석 (Cause)
- 결과를 모르는 결제를 실패로 단정하지 않은 것은 맞지만, 마무리를 점주의 행동에만 맡겼다.
- 하루 지난 주문을 닫는 `CardChargeExpireScheduler`는 돈이 나갔을 수 있는 '승인 중'을 일부러 건드리지 않는다.

### 🛠️ 해결 방법 (Solution)
- `CardChargeReconcileScheduler`가 10분마다, 10분 넘게 '승인 중'인 충전의 결제사 기록을 조회해 마무리한다.

| 결제사 기록 | 처리 |
|---|---|
| 승인됨, 주문번호·금액 같음 | 예치금에 더하고 완료 |
| 중단·만료, 전액 취소 | 실패로 닫음 |
| 금액이나 주문번호가 다름 | 그대로 두고 오류 로그 |
| 아직 진행 중, 조회 실패 | 그대로 두고 다음 차례에 다시 확인 |

- 조회만 하고 승인을 새로 보내지 않는다. 점주가 떠난 뒤에 카드에서 돈이 빠져나가면 안 된다.
- 점주의 다시 확인과 겹쳐도 `CardChargeTxService.complete`가 주문을 잠그고 상태를 확인해 한 번만 충전한다.
- 한 건이 실패해도 나머지는 계속하고, 결제사가 연달아 3번 응답하지 않으면 그 차례는 멈춘다.
- 결제사가 먼저 알려 주는 방식(웹훅)은 바뀌지 않는 접속 주소가 필요해 택하지 않았다.
- 회귀 테스트: `CardChargeServiceTest.reconcile_*` 7개. 금액·주문번호 비교와 "이미 완료됨" 확인을 빼면 관련 테스트가 실패하는 것을 확인했다.

### 💡 성과 및 깨달음 (Insight)
- "모름" 상태를 만들었으면, 사람이 아무것도 하지 않아도 그 상태가 끝나는 길까지 만든다.

## 5.32 비밀번호 찾기가 항상 500 오류로 끝나던 문제

### 📌 문제 현상 (Issue)
- 비밀번호 찾기를 요청하면 항상 500 `MAIL_TEMPLATE_NOT_FOUND`가 나왔다.
- 로컬에서 메일 비밀번호가 거절되는 원인을 찾다가 발견했다. 메일 비밀번호가 맞아도 쓸 수 없는 상태였다.

### 🔍 원인 분석 (Cause)
- 메일 문구를 DB(`mail_template`)에서 읽는데, 그 행을 넣는 코드도 화면도 없었다. 단위 테스트는 가짜 템플릿을 넣어 통과했다.
- 다른 메일은 커밋 뒤에 따로 보내는데, 이 기능만 트랜잭션 안에서 바로 보냈다. 템플릿이 있었더라도 메일 서버가 실패하면 저장까지 취소되고 500이 나간다.
- 가입·인증 메일의 보내는 주소가 설정되지 않아, 로그인하는 메일 계정과 다른 `noreply@inout.com`을 쓰고 있었다.

### 🛠️ 해결 방법 (Solution)
- `AuthServiceImpl.resetPassword`는 재설정 정보를 저장하고 `SignupMailEvent`만 발행한다. 메일은 커밋 뒤 별도 스레드에서 보낸다.
- 문구는 다른 가입 메일처럼 코드에 두고, 쓰이지 않게 된 `MailTemplate`·`MailTemplateRepository`·`MailTemplateCacheService`를 지웠다.
- 보내는 주소의 기본값을 메일 계정(`spring.mail.username`)으로 맞췄다.
- 화면은 "전송 완료" 대신 "보내고 있습니다. 몇 분이 지나도 오지 않으면 다시 요청해 주세요"라고 안내한다.
- 회귀 테스트: `SignupApprovalFlowTest.resetPassword_mailFails_stillSaved`(실제 DB, 메일 실패), `AuthServiceImplTest.resetPassword_Success`

### 💡 성과 및 깨달음 (Insight)
- 가짜로 넣어 준 데이터가 실제 환경에도 있는지는 단위 테스트가 알려 주지 않는다. DB에서 읽는 설정값은 실제 DB를 쓰는 테스트로도 확인한다.

---

## 5.33 확인 창을 연 채 화면을 옮기면 창이 따라와 앞 화면의 처리가 실행되던 문제

### 📌 문제 현상 (Problem)
- 본사 배송 상세에서 "이 배송을 완료 처리할까요?" 창을 연 채 다른 화면으로 가면 창이 그대로 남았고, 거기서 누르면 앞의 배송이 완료됐다. (2026-12-24 배포 서버 점검에서 발견)

### 🔍 원인 분석 (Cause)
- 확인 창은 화면마다 있지 않고 `App`에 하나만 있는 `DialogHost`가 그린다. 화면(라우트)이 바뀌어도 `DialogHost`는 그대로라 창도 남았다.

### 🛠️ 해결 방법 (Solution)
- `DialogHost`가 주소(`pathname`)가 바뀌면 남은 창을 모두 취소로 끝낸다. 창만 지우면 기다리던 `await confirmDialog()`가 끝나지 않으므로 취소 값을 돌려준다.
- 확인: 로컬 화면에서 창을 열고 뒤로 가면 닫히고 처리되지 않는 것, [취소]·[확인]은 그대로인 것을 직접 확인했다. (화면 자동 테스트는 없음)

### 💡 성과 및 깨달음 (Insight)
- 앱 전체에 하나만 두는 창·알림은 화면이 바뀔 때 어떻게 되는지 따로 정해 두어야 한다.

---

## 5.34 장바구니 추천대로 발주하면 모두 거절되던 문제

### 📌 문제 현상 (Symptom)
- 직원 장바구니의 '스마트 추천'에서 [추천 수량 담기]를 누르고 그대로 신청하면 `STOCK_SHORTAGE`로 거절됐다. 배포 서버에 나온 추천 11개가 모두 본사 재고보다 많은 수량이었다.

### 🔍 원인 분석 (Cause)
- 매장 재고(`StoreStock`)가 생기기 전에 만든 기능이라, 우리 매장이 아니라 **본사 창고**에 부족한 상품을 찾고 있었다. 본사에 모자란 상품을 매장에 권하니 거절될 수밖에 없었다.
- 매장 재고를 처음 만들 때 본사 상품의 안전재고를 그대로 복사하는 것도 같은 종류의 문제였다. 10통을 받았는데 바로 '부족'으로 보였다.

### 🛠️ 해결 방법 (Solution)
- 추천은 우리 매장 재고 + 아직 받지 않은 발주를 기준으로, 안전재고 이하이거나 최근 7일 사용 속도로 3일 안에 떨어지는 상품만 고른다. **안전재고 + 7일 사용량**까지만 채우고, 본사에 남은 수량을 넘지 않는다.
- 매장 안전재고는 0에서 시작하고 점주가 정한다. 이미 있는 값은 바꾸지 않는다.
- 회귀 테스트: `StockEmpServiceAiSuggestionTest` 6개, `StoreStockFlowTest.newStoreStock_startsWithoutSafetyStock`

### 💡 성과 및 깨달음 (Insight)
- 같은 '재고'라도 본사와 매장은 다른 값이다. 데이터 구조를 나누면 예전 값을 쓰던 기능을 모두 다시 확인해야 한다.
- 추천은 목록이 나오는지가 아니라, 그대로 눌렀을 때 끝까지 되는지로 확인한다.

---

## 5.35 데모 데이터를 매일 새로 만들어도 날짜가 그대로던 문제

### 📌 문제 현상 (Symptom)
- 매일 정해진 시각에 데모 데이터를 새로 만드는데, 서버를 며칠 켜 두면 발주·거래 날짜가 서버를 켠 날에 머물렀다.

### 🔍 원인 분석 (Cause)
- 데모 생성기는 스프링이 하나만 만들어 계속 쓰는 객체인데, 기준 시각을 필드에서 `now = LocalDateTime.now()`로 정했다. 필드 값은 서버를 켤 때 한 번만 정해진다.

### 🛠️ 해결 방법 (Solution)
- `generate()`를 부를 때마다 기준 시각을 새로 정한다. 자동 재생성은 매일 밤 12시(한국 시각)로 옮기고, 12시 직후에 만들어도 '오늘 발주'가 어제 날짜가 되지 않게 했다.
- 회귀 테스트: `DemoSupplySetupTest.regenerateAtMidnight`

### 💡 성과 및 깨달음 (Insight)
- 하나만 만들어 계속 쓰는 객체(싱글턴)의 필드에는 부를 때마다 달라지는 값을 초기값으로 두지 않는다.

---

## 5.36 카드 충전을 한 번이라도 하면 데모 데이터를 새로 만들지 못하던 문제

### 📌 문제 현상 (Symptom)
- 배포 서버에서 `POST /api/dummy/reset`이 500으로 끝났다. 로컬과 테스트에서는 성공했다.

### 🔍 원인 분석 (Cause)
- 지우는 목록에 나중에 생긴 표(`card_charge`, `card_charge_cancel`, `work_contract` 등)가 빠져 있었다. 데모 데이터에는 이 표의 행이 없어서, 화면에서 카드 충전을 해 본 DB에서만 외래 키 때문에 회원을 지우지 못했다.

### 🛠️ 해결 방법 (Solution)
- 빠진 표 5개를 회원·매장보다 먼저 지운다. 삭제는 한 트랜잭션이라 실패했을 때 기존 데이터는 그대로 되돌아갔다.
- 회귀 테스트: `DemoSupplySetupTest.regenerateWithCardChargeAndContract`

### 💡 성과 및 깨달음 (Insight)
- 초기화 기능은 방금 만든 데이터가 아니라, 화면에서 쓰던 데이터가 쌓인 상태에서 시험해야 한다.

---

## 5.37 점주가 쓴 문의 글에 삭제 버튼이 나오지 않던 문제

### 📌 문제 현상 (Symptom)
점주가 본사에 보낸 자기 문의를 열어도 "글 삭제" 버튼이 보이지 않았다. 서버의 삭제 API는 정상이었고 화면을 처음 만들 때부터 있던 문제다. 화면 코드 검사에서 나온 지적을 고친 뒤 바뀐 화면을 하나씩 눌러 보다가 찾았다.

### 🔍 원인 분석 (Cause)
화면이 로그인 토큰의 `id`·`userId`와 글쓴이 번호를 비교해 버튼을 보여 줬다. 토큰에는 이메일(`sub`)과 역할만 있고 회원 번호가 없어, `"undefined"`와 번호를 비교한 셈이라 언제나 남의 글로 판단했다. 오류가 나지 않고 버튼만 사라져 알아채기 어려웠다.

### 🛠️ 해결 방법 (Solution)
* 서버가 문의 상세 응답에 `mine`(보는 사람이 쓴 글인지)을 함께 보내고, 화면은 이 값으로 버튼을 보여 준다. 삭제할 때 서버가 확인하는 기준(글쓴이 번호가 같은지)과 같다.
* 화면 테스트의 토큰도 서버가 주는 것과 같게 회원 번호 없이 만들었다. 예전 조건으로 되돌리면 테스트가 실패한다.

### 💡 성과 및 깨달음 (Insight)
* 실제 화면에서 점주가 자기 글을 지울 수 있고, 직원이 쓴 글에는 버튼이 나오지 않는 것을 확인했다.
* 권한에 따라 버튼을 보일지는 서버가 정해 알려 주는 편이 안전하다. 화면이 따로 계산하면 서버와 기준이 어긋나도 드러나지 않는다.

---

## 5.38 날이 바뀌어도 하루 결제 한도가 돌아오지 않던 문제

### 📌 문제 현상 (Symptom)
오늘 결제한 금액이 0원인 직원에게 1일 한도 300,000원을 정하고 56,000원을 결제하자 "1일 예치금 사용 한도를 초과했습니다"로 거절됐다. 며칠 전에 쓴 273,100원이 오늘 쓴 금액으로 남아 있었다. 데모 계정에는 한도가 없어 드러나지 않았고, 배포 전 점검에서 찾았다.

### 🔍 원인 분석 (Cause)
`today_used_deposit`에는 금액만 있고 **언제 쓴 금액인지**가 없었다. 밤 12시에 0으로 되돌리는 작업(`DepositLimitScheduler`)에 기대는 구조인데, 이 작업은 기본으로 꺼져 있었고 켜야 한다는 안내도 없었다. 켜더라도 그 시각에 서버가 꺼져 있으면 건너뛴다.

### 🛠️ 해결 방법 (Solution)
* 마지막으로 쓴 날(`deposit_used_date`)을 함께 저장한다. 그날이 오늘이 아니면 0원으로 본다. 밤 12시에 되돌리던 작업은 지웠다.

```java
public long depositUsedOn(LocalDate day) {
    return day.equals(this.depositUsedDate) ? this.todayUsedDeposit : 0L;
}
```

* 거래 내역을 매번 합산하는 방법은 쓰지 않았다. 결제 두 건이 겹치면 뒤 결제가 앞 결제를 못 본 채 합산할 수 있다(MySQL은 트랜잭션이 처음 읽은 시점의 데이터를 보여 준다). 내역까지 잠그면 다른 사람의 결제끼리 서로를 기다릴 수 있다. 회원 행 하나만 잠그는 지금 방식(2.9)을 그대로 쓴다.
* 회귀 테스트: `UserDailyDepositLimitTest.nextDay_startsFromZero`, `ItemLockOrderTest.yesterdayUsage_doesNotBlockToday`

### 💡 성과 및 깨달음 (Insight)
* 정해진 시각의 작업이 성공해야만 맞는 값은, 그 작업을 놓치면 틀린 값이 된다. 값에 날짜를 붙이면 읽을 때 스스로 판단할 수 있다.

---

## 5.39 데모 데이터를 새로 만들다 실패하면 빈 사이트가 남던 문제

### 📌 문제 현상 (Symptom)
시험용 DB에서 만들기 도중 일부러 오류를 내자 사용자·매장·상품이 모두 0개가 됐다. 본사 계정도 없어 다시 초기화할 수도 없고, 서버를 다시 켜야 복구됐다.

### 🔍 원인 분석 (Cause)
지우기와 만들기가 서로 다른 트랜잭션이었다. 지운 것이 먼저 커밋돼, 만들기가 실패해도 되돌아가지 않았다. 매일 밤 12시 작업도 같은 방식이었다.

### 🛠️ 해결 방법 (Solution)
* `DummyDataService.reset()` 한 트랜잭션에서 지우고 만든다. 밤 12시 작업, 초기화 API, 서버를 켤 때가 모두 이것을 쓴다.
* 커밋한 뒤 본사 대시보드(5분)와 재고 알림(3분) 캐시를 비운다. 그대로 두면 지운 데이터가 잠깐 나온다.
* 회귀 테스트: `DummyDataResetTest`, `DummyDataCacheTest`. 트랜잭션을 떼면 앞 테스트가 실패한다.

### 💡 성과 및 깨달음 (Insight)
* "모두 지우고 다시 만들기"는 중간에 실패했을 때 무엇이 남는지부터 정해야 한다.

## 5.40 배포 서버에서만 "배송 도착" 알림이 저장되지 않던 문제

### 📌 문제 현상 (Symptom)
배송 완료를 처리하면 화면에는 성공으로 나오는데, 점주의 아이폰에 알림이 오지 않고 앱의 알림 목록에도 없었다. "배송 출발" 알림은 잘 왔다. 로컬과 자동 테스트에서는 모두 정상이었다.

### 🔍 원인 분석 (Cause)
* 처음에는 휴대폰으로 보내는 단계를 의심했다. 기기 등록이 정상이고 애플이 서버의 서명을 받아들이는 것을 확인해 범위를 좁혔고, 알림 목록에도 없다는 점에서 저장 단계의 문제로 돌아왔다.
* 서버 로그에 `Check constraint 'notification_chk_1' is violated`가 있었다. 하이버네이트는 MySQL 8에 테이블을 만들 때 enum 칼럼에 "이 값만 허용" 규칙(CHECK)을 붙인다. `ddl-auto`는 이 규칙을 나중에 고치지 않아, 테이블을 만든 뒤 추가한 `DELIVERY_ARRIVED`와 `STOCK_LOW`가 거절됐다.
* 로컬 MySQL은 이 규칙을 지원하지 않는 버전이고, 테스트는 매번 테이블을 새로 만들어 규칙에 최신 값이 들어간다. **예전에 만든 DB에서만** 생기는 문제였다.

### 🛠️ 해결 방법 (Solution)
* 서버가 켜질 때 하이버네이트가 만든 enum 값 제한을 찾아 없앤다(`EnumCheckDropRunner`). 값은 자바 enum이 이미 확인한다. 직접 이름을 지은 규칙은 건드리지 않는다.
* 옛 규칙이 있는 테이블을 테스트에서 일부러 만들어, 고치기 전에는 저장이 거절되고 고친 뒤에는 저장되는 것을 확인한다(`EnumCheckDropRunnerTest`).
* 휴대폰 알림은 실패만 기록하던 것을 "기기 1대 중 1대 전달"처럼 결과까지 한 줄로 남긴다.
* 배포 서버에서 규칙을 없앤 뒤 아이폰에 알림이 오는 것을 확인했다.

### 💡 성과 및 깨달음 (Insight)
* 새 DB로만 하는 테스트는 "예전 DB에 새 코드를 올리는" 상황을 확인하지 못한다. 배포에서는 코드뿐 아니라 이미 있는 테이블의 상태도 함께 봐야 한다.
* 뒤에서 따로 처리하는 일은 실패해도 화면이 성공으로 보인다. 결과를 기록에 남겨야 어디서 멈췄는지 바로 알 수 있다.

---

## 5.41 고칠 것이 없는 요청이 "서버 오류"로 남던 문제

### 📌 문제 현상 (Symptom)
서버 오류를 슬랙으로 알리기 전에, 어떤 상황이 서버 오류로 남는지 테스트로 확인했다. 본문 종류가 다른 요청, 깨진 파일 요청, 줄 수 없는 형식의 답을 요구한 요청, 답을 받는 도중 창을 닫은 경우가 모두 500과 ERROR 기록으로 남았다.

### 🔍 원인 분석 (Cause)
이 예외들을 따로 처리하지 않아 마지막 `Exception` 처리로 떨어졌다. 앞서 "값이 빠짐, 형식이 틀림"은 400으로 나눴지만 나머지 종류가 빠져 있었다.

### 🛠️ 해결 방법 (Solution)
* 형식이 맞지 않는 요청은 400과 INFO 한 줄로 남긴다.
* 연결이 끊긴 경우는 답을 받을 곳도, 고칠 것도 없어 DEBUG로만 남긴다.
* 고치기 전에는 실패하고 고친 뒤에는 통과하는 테스트를 넣었다(`GlobalExceptionHandlerBadRequestTest`).

### 💡 성과 및 깨달음 (Insight)
* 알림을 붙이기 전에 "ERROR는 사람이 봐야 하는 것"이라는 기준이 실제로 지켜지는지 먼저 봐야 한다. 그렇지 않으면 봇의 요청마다 알림이 울려 진짜 오류를 놓친다.

---

## 5.42 발주가 쌓이면 점주 발주 목록이 느려지던 문제

### 📌 문제 현상 (Symptom)
발주 20,000건을 넣고 부하 테스트(`load/`)를 하자, 동시 100명일 때 요청의 95%가 끝나는 시간이 약 4초였다. 데모 데이터만 있을 때는 드러나지 않았다. 점주 발주 목록은 혼자 열어도 약 270ms가 걸렸다.

### 🔍 원인 분석 (Cause)
* 주소별로 재 보니 점주 발주 목록만 유독 느렸고, 이 주소를 빼고 같은 부하를 주면 시간이 크게 줄었다.
* 품목(1:N)을 함께 읽으면서 쪽을 나누면 DB에서 자를 수 없어, 하이버네이트가 매장의 발주를 전부 읽은 뒤 메모리에서 10건만 남긴다. 로그에 `HHH90003004` 경고가 있었다.
* 본사·직원 목록은 이미 번호부터 나누는 방식으로 고쳤지만 점주 목록이 빠져 있었다.

### 🛠️ 해결 방법 (Solution)
* 발주 번호만 먼저 쪽을 나누고, 그 번호의 내용만 가져온다(`findOwnerOrderIds` → `findAllWithDetailsByIdIn`). 목록 하나가 약 22ms가 됐다.
* 테스트에서 `hibernate.query.fail_on_pagination_over_collection_fetch=true`를 켜, 같은 조회가 다시 생기면 경고가 아니라 실패가 되게 했다.

### 💡 성과 및 깨달음 (Insight)
* 데이터가 적으면 느린 조회가 보이지 않는다. 경고 로그도 사람이 찾아보지 않으면 없는 것과 같아, 테스트가 실패하게 만드는 편이 낫다.

---

## 5.43 본사 승인이 몰리면 요청이 30초씩 멈추던 문제

### 📌 문제 현상 (Symptom)
발주 100건을 본사 두 명이 겹쳐서 승인하는 부하 테스트에서 요청이 30초씩 멈췄다가 실패했다. 5번 중 4번 생겼다. 돈과 재고는 틀어지지 않았고, 실패한 발주는 승인 대기로 남았다.

### 🔍 원인 분석 (Cause)
* 로그에 `Connection is not available, request timed out after 30000ms (total=10, active=10, idle=0)`이 있었다.
* `approveOrder`가 트랜잭션을 열어 발주 상태를 확인한 채로, `REQUIRES_NEW`인 안쪽 메서드를 불렀다. 승인 1건이 DB 연결을 2개 잡는다. 10건이 하나씩 잡으면 모두 두 번째를 기다린다. 알림 저장에서 겪은 것(5.2)과 같은 구조다.
* 100건 동시 승인 테스트는 안쪽 메서드를 바로 불러서 잡지 못했다.

### 🛠️ 해결 방법 (Solution)
* `approveOrder`의 트랜잭션과 상태 확인을 없앴다. 안쪽에서 발주를 잠근 뒤 같은 확인을 하므로 막아 주는 것은 그대로다.
* `StockConcurrencyTest`가 화면이 부르는 `approveOrder`로 승인하게 바꿨다. 고치기 전 코드에서는 같은 오류로 실패한다.
* 같은 발주를 한 명은 승인, 한 명은 반려하는 시험 100쌍에서 모두 한쪽만 처리되는 것도 확인했다.

### 💡 성과 및 깨달음 (Insight)
* 동시성 테스트는 핵심 메서드가 아니라 실제로 불리는 입구부터 시작해야 한다.
* 부하 테스트는 한 번 통과했다고 끝이 아니다. 첫 번째는 우연히 통과했다.

---

## 5.44 지난 날짜 연차와 여러 날짜리 반차가 신청되던 문제

### 📌 문제 현상 (Symptom)
배포 서버에서 직원의 저장 기능을 점검하다가, 이미 지난 12월 1일의 연차가 그대로 접수되는 것을 찾았다.

### 🔍 원인 분석 (Cause)
* 신청할 때 시작일과 종료일의 순서, 다른 연차와 겹치는지만 확인했다.
* "반차는 하루만"은 점주가 날짜를 바꿀 때와 AI 도우미가 신청서를 채울 때만 확인했다. 같은 규칙이 세 곳에 따로 있어 정작 신청하는 곳에서 빠졌다.

### 🛠️ 해결 방법 (Solution)
* 날짜 규칙을 `AnnualLeaveService.requireSubmittable` 한 곳에 모으고, 바로 신청·임시저장 신청·AI 도우미가 함께 쓴다.
* 연차와 반차는 오늘부터, 병가는 지난 날짜도 받는다. 병가는 아픈 뒤에 신청하는 일이 많기 때문이다. 점주가 이미 신청된 연차를 바로잡을 때는 지난 날짜도 고칠 수 있다.
* 매일 밤 만드는 데모 데이터에 "9일 전 연차"가 있어, 그대로 막았으면 데모 만들기가 실패했다. 이 기록을 병가로 바꿨다.
* 날짜가 고정된 기존 테스트는 시간이 지나면 깨지므로 실행하는 날을 기준으로 바꿨다.

### 💡 성과 및 깨달음 (Insight)
* 규칙을 여러 곳에 적으면 한 곳이 빠진다. 규칙을 새로 막을 때는 그 메서드를 부르는 곳을 모두 찾아본다.

---

# 부록 A. 사고 방지 체크리스트 (개인 원칙)

1. **재고·잔액 등 자원 차감 전에는 락 획득 후 반드시 `refresh`로 영속성 컨텍스트를 최신화한다.**
2. **검증(Check)과 실행(Execute)은 2-Pass로 격리한다.** 실패 시 보상 트랜잭션이 복구할 대상을 명확히 분리해야 한다.
3. **외부 I/O(메일, 알림, 외부 API)는 비즈니스 트랜잭션 내에 두지 않는다.** `AFTER_COMMIT` 이벤트 + `@Async` 처리를 기본으로 적용한다. (AFTER_COMMIT에서 같은 스레드로 DB를 쓰면 연결을 두 개 잡는다 — 5.2)
4. **CUD 연산 전에는 사전 검증(Fail-Fast)을 거쳐 무효 데이터가 DB에 저장되지 않도록 방어한다.**
5. **프로필 전용 설정 파일(`application-dev.properties`)에는 하드코딩 리터럴 대신 Placeholder(`${VAR:DEFAULT}`) 구조를 사용한다.**
6. **의존성 충돌 발생 시 소스 코드 확인에 앞서 `dependencyInsight`로 실제 런타임 클래스패스를 점검한다.**
7. **상태 코드·resultCode처럼 클라이언트와 약속한 값은 한곳(`ErrorCode`)에만 정의한다.** 호출하는 곳에서 숫자나 문자열을 직접 적지 않는다.
8. **취소해야 하는 실패는 반환값이 아니라 예외로 알린다.** 설계를 바꾸면 쓰이지 않게 된 클래스·메서드도 함께 정리한다.
9. **상태를 바꾸기 전 확인은 잠금을 잡은 뒤, 바꾸는 메서드 안에서 한다.** (2.3, 2.4)
10. **boolean 필드를 `isXxx`로 지으면 JSON 이름을 `@JsonProperty`로 직접 적는다.** (5.3)
11. **캐시를 두면 그 값을 바꾸는 모든 메서드에 비우기를 붙인다.** (2.5)
12. **AI가 "확실하다"고 해도 돈·재고로 이어지는 값은 모델 밖의 기준으로 한 번 더 거른다.** (5.4)
13. **비어 있을 수 있는 연관을 조회 조건에 쓸 때는 `LEFT JOIN`을 직접 적는다.** (5.5)
14. **수요·소진량은 어떤 기록을 더했는지 확인하고, AI가 실패해 대체 경로로 갔으면 결과에 표시한다.** (5.6)
15. **들어오는 물건의 흐름은 재고가 늘어야 끝난다. 상태만 바꾸는 길은 막는다.** (5.7)
16. **브라우저 기본 창(`window.confirm`·`prompt`·`alert`)을 쓰지 않는다. 화면 안 확인 창(`confirmDialog`)으로 묻는다.** (5.8)
17. **프레임워크 안에서 던진 예외는 감싸져 올라올 수 있다. 특정 예외를 잡는 catch는 실제 경로 테스트로 걸리는지 확인한다.** (5.9)
18. **API를 만들면 화면에서 부르는 곳까지 확인한다.** 테스트 통과는 "쓰이고 있다"는 뜻이 아니다. (5.10)
19. **조건이 안 맞으면 조용히 끝나는 메서드는 "불렀는지"가 아니라 결과가 생겼는지 테스트한다.** (5.11)
20. **차이를 더하는 방식으로 고칠 때는 다른 길이 이미 고친 만큼을 뺀다.** (5.12)
21. **쪽을 나눠 받은 목록을 화면에서 다시 거르지 않는다. 조건은 쿼리에 넣는다.** (5.14)
22. **이미 반영된 기록을 시각으로 가리지 않는다. 값을 읽을 때 함께 본 이력 번호로 비교한다.** (5.15)
23. **사람이 화면을 보고 정하는 처리는 화면이 본 값을 함께 받아, 잠근 뒤 지금 값과 비교한다.** (5.16)
24. **대시보드 숫자는 눌러서 나오는 목록과 같은 기준으로 세고, 불러오지 못한 값을 0으로 보이지 않는다.** (5.17)
25. **테스트는 DB뿐 아니라 Redis도 개발 앱과 나눈다.** (5.18)
26. **'읽음'과 '처리함'은 다른 값이다. 할 일 숫자는 일을 끝냈을 때만 줄어야 한다.** (5.19)
27. **보면 안 되는 값은 화면에서 숨기지 말고 응답에서 뺀다. 실패 안내를 정상 값 칸에 저장하지 않는다.** (5.20)
28. **같은 대상의 권한 확인은 한 메서드로 모은다. 첨부파일은 글을 볼 수 있는 규칙을 그대로 따른다.** (5.21)
29. **글을 지울 때 딸린 파일도 지운다. 되돌릴 수 없으므로 커밋된 뒤에 지운다.** (5.22)
30. **시각을 나중에 옮기는 데이터에서 누계 칸(잔액·재고)은 날짜를 정한 뒤 날짜 순으로 다시 계산한다.** (5.23)
31. **사람이 읽는 설명 글을 읽어서 판단하지 않는다. 원래 건은 칸으로 남기고, 찾지 못하면 그럴듯한 기본값 대신 모른다고 보여 준다.** (5.24)
32. **배포 전에 운영 설정(`prod`, 운영과 같은 MySQL)으로 한 번 켜 보고 시작 로그의 경고를 읽는다.** 개발 DB는 정렬 방식 같은 운영 DB 설정과 다를 수 있다. (5.25)
33. **쿼리에서 `YEAR()`·`MONTH()`로 달을 나누지 않는다. 기간의 시작과 끝을 자바에서 정해 넘긴다.** (5.30)
34. **외부 결과를 몰라 멈춰 두는 상태에는 저절로 마무리하는 작업을 함께 만든다.** (5.31)
35. **DB에 있어야 동작하는 데이터는 넣는 코드까지 함께 만들고, 실제 DB를 쓰는 테스트로 확인한다.** (5.32)
36. **앱 전체가 함께 쓰는 창은 화면을 옮길 때 닫히게 한다.** (5.33)
37. **추천·자동 채우기 값은 그대로 눌렀을 때 거절되지 않는지까지 테스트한다.** (5.34)
38. **싱글턴 객체의 필드에 `now()` 같은 "지금" 값을 넣지 않는다.** (5.35)
39. **회원·매장을 참조하는 표를 새로 만들면 `DummyDataService`의 지우는 목록에도 넣는다.** (5.36)
40. **내 글인지 같은 권한 판단은 화면에서 다시 계산하지 않고 서버가 알려 준 값을 쓴다.** (5.37)
41. **ERROR는 사람이 봐야 하는 문제에만 쓴다. ERROR 기록은 슬랙 알림으로 이어진다.** (5.41)
42. **1:N을 함께 읽으면서 쪽을 나누지 않는다. 번호부터 나누고 내용을 가져온다.** (5.42)
43. **`REQUIRES_NEW`를 부르는 쪽은 트랜잭션을 열지 않는다. 동시성 테스트는 실제 입구부터 부른다.** (5.2, 5.43)
44. **같은 규칙은 한 곳에 둔다. 새로 막을 때는 부르는 곳(데모 데이터 포함)을 모두 확인한다.** (5.44)

```

```
