# INOUT 대표 트러블슈팅 8가지

> **문서 성격**  
> INOUT을 만들며 겪은 문제 중 **트랜잭션·동시성, 비동기 처리, 예외·인증, AI 검증**을 대표하는 8가지를 골랐습니다.  
> 각 사례는 문제 현상 → 원인 분석 → 해결 방법 순서로 정리했고, 해결 방법 끝에 어떻게 검증했는지 적었습니다.

---

## 0. 한눈에 보기

| # | 분류 | 문제 | 해결 | 확인 방법 |
|---|------|------|------|-----------|
| 1 | 트랜잭션 | 일부 품목만 차감된 채 전액 환불 | 전부 검사한 뒤에만 차감 (2단계) | 회귀 테스트, 예전 코드로 되돌리면 실패 |
| 2 | 동시성·JPA | 비관적 락을 잡았는데도 버전 충돌 | 잠그면서 최신 값으로 다시 읽기 (`refresh`) | 100건 동시 승인 후 재고 100 → 0, 예외 0건 |
| 3 | 동시성·DB | H2에서는 통과, MySQL에서는 교착 상태 | 번호를 먼저 읽고 기본 키로 하나씩 잠금 | MySQL 8 테스트, 예전 방식으로 되돌리면 실패 |
| 4 | 동시성·정합성 | 실사 두 건이 같은 재고 차이를 두 번 차감 | 시각 대신 마지막 이력 번호로 비교 | 1,500번 반복 중 실패 442번 → 0번 |
| 5 | 비동기 처리 | 메일 지연·실패가 승인을 막고, 알림 저장이 동시 승인을 멈춤 | 커밋 이후 이벤트 + 별도 스레드 | 100건 동시 승인 테스트, `@Async`를 빼면 실패 |
| 6 | 예외 설계 | 같은 실패가 API마다 다른 상태 코드로 응답 | `ErrorCode` 한 곳에 상태·코드·문구 정의 | 모든 오류 코드의 규칙을 테스트로 검사 |
| 7 | 인증 | 승인 대기 계정에 "비밀번호가 틀렸다"고 안내 | 비밀번호를 확인한 뒤에 계정 상태를 확인 | 실제 인증 경로 테스트, 순서를 되돌리면 실패 |
| 8 | AI 검증 | 본사 발주 초안이 2억 8천만 원 | 수요를 출고량으로만 세고, AI 수량을 계산값과 대조 | 회귀 테스트, 다시 만든 초안 약 275만 원 |

---

## 1. 일부 품목만 재고가 차감된 채 전액 환불되던 문제

**코드**: [`OrderApprovalTxService`](../src/main/java/com/jstudy/inout/order/service/OrderApprovalTxService.java) / **테스트**: [`OrderApprovalPartialStockTest`](../src/test/java/com/jstudy/inout/order/service/OrderApprovalPartialStockTest.java)

### ■ 문제 현상 (Issue)
- 본사가 품목 3개짜리 발주를 승인할 때 마지막 품목만 재고가 부족하면, 앞의 두 품목은 재고가 빠졌는데 점주에게는 전액이 환불됐습니다.

### ■ 원인 분석 (Cause)
- 한 반복문에서 품목마다 검사와 차감이 동시에 이루어졌습니다.
- 세 번째 품목에서 예외가 나자 이를 잡아 환불·반려를 커밋했는데, 그때 앞의 두 품목 차감도 같이 커밋됐습니다.

### ■ 해결 방법 (Solution)
- 1단계에서 모든 품목을 잠그고 최신 값으로 다시 읽어(`refresh`) 수량만 검사합니다.
- 전부 통과했을 때만 2단계에서 차감합니다.
- 검증: `OrderApprovalPartialStockTest`. 예전 순서로 되돌리면 테스트가 실패하는 것을 확인했습니다.

---

## 2. 비관적 락을 잡았는데도 동시 승인에서 버전 충돌이 나던 문제

**코드**: [`OrderApprovalTxService`](../src/main/java/com/jstudy/inout/order/service/OrderApprovalTxService.java) / **테스트**: [`StockConcurrencyTest`](../src/test/java/com/jstudy/inout/stock/service/StockConcurrencyTest.java)

### ■ 문제 현상 (Issue)
- 재고 100개인 상품의 발주 100건을 동시에 승인하자, 비관적 락과 `@Version`을 모두 적용했는데도 일부가 `ObjectOptimisticLockingFailureException`으로 실패했습니다.

### ■ 원인 분석 (Cause)
- 같은 트랜잭션에서 이미 읽은 상품은 JPA 1차 캐시에 남아 있습니다.
- DB에서는 락을 정상으로 잡았지만, 코드가 쓰는 객체는 락을 기다리기 전의 예전 값이었습니다. 그래서 저장할 때 예전 버전 번호로 수정하려다 충돌했습니다.

### ■ 해결 방법 (Solution)
- `entityManager.refresh(item, PESSIMISTIC_WRITE)`로 락을 잡은 상태에서 DB의 최신 값과 버전을 다시 읽습니다.
- 검증: `StockConcurrencyTest`. 100건을 동시에 승인해 재고가 정확히 0이 되고, 동시성 예외가 0건인 것을 확인했습니다.

---

## 3. H2 테스트는 통과했는데 MySQL에서는 교착 상태가 나던 문제

**코드**: [`DeliveryIssueService`](../src/main/java/com/jstudy/inout/request/service/DeliveryIssueService.java) / **테스트**: [`DeliveryIssueFlowTest`](../src/test/java/com/jstudy/inout/request/DeliveryIssueFlowTest.java)

### ■ 문제 현상 (Issue)
- 서로 다른 발주의 배송 이상 신고 6건을 로컬 MySQL에서 동시에 처리하자, 3건은 버전 충돌로 거절되고 일부 환불은 교착 상태(MySQL 1213)로 실패했습니다.
- 실패한 요청은 모두 롤백되어 재고와 예치금은 틀어지지 않았습니다.

### ■ 원인 분석 (Cause)
- 이미 읽어 둔 상품을 잠금 조회로 다시 찾자, 잠금을 기다리는 사이 바뀐 버전 때문에 바로 충돌이 났습니다.
- 인덱스가 없는 조건으로 `FOR UPDATE` 조회를 해서, InnoDB가 다른 발주의 행까지 잠그려 했습니다. H2는 조건에 맞는 행만 잠가 재현되지 않았습니다.

### ■ 해결 방법 (Solution)
- 이미 읽어 둔 것은 `entityManager.refresh(x, PESSIMISTIC_WRITE)`로 잠급니다.
- 조건으로 찾을 때는 번호만 먼저 읽고, 기본 키로 하나씩 잠급니다.
- 검증: 처음에는 MySQL에 직접 동시 요청을 보내 확인했습니다. 이후 테스트 DB를 MySQL 8로 옮기고 `DeliveryIssueFlowTest`에 같은 상황을 추가했습니다. 예전 방식으로 되돌리면 테스트가 실패합니다.

---

## 4. 실사 두 건이 같은 재고 차이를 두 번 빼던 문제

**코드**: [`StockCountService`](../src/main/java/com/jstudy/inout/stock/service/StockCountService.java) / **테스트**: [`StockCountServiceTest`](../src/test/java/com/jstudy/inout/stock/service/StockCountServiceTest.java)

### ■ 문제 현상 (Issue)
- 실사 승인 테스트가 전체 테스트에서 가끔 실패했습니다. 다시 돌려 넘기지 않고 1,500번 반복해 보니 442번 실패했습니다.
- 테스트만의 문제가 아니라, 실제 매장 재고도 같은 차이만큼 두 번 빠질 수 있었습니다.

### ■ 원인 분석 (Cause)
- 다른 실사가 이미 고친 수량인지를 이력의 시각으로 판단했습니다.
- 두 시각이 같게 찍히거나, 다른 실사를 승인하는 도중에 실사표를 만들면 이미 반영된 것과 아닌 것을 구별하지 못했습니다.

### ■ 해결 방법 (Solution)
- 실사표를 만들 때 그때까지의 마지막 실사 이력 번호를 함께 저장하고, 그 번호보다 뒤의 이력만 계산에 넣습니다.
- 수량과 이력 번호를 같은 순간의 값으로 읽도록 실사표 만들기를 `REPEATABLE_READ`로 실행합니다.
- 검증: `StockCountServiceTest`에 회귀 테스트 5개를 넣었습니다. 같은 1,500번 반복에서 H2와 MySQL 5.7 모두 실패가 0번이었고, 회귀 테스트는 지금 MySQL 8에서 실행합니다.

---

## 5. 메일 발송이 발주 승인을 막고, 알림 저장이 동시 승인을 멈추게 하던 문제

**코드**: [`OrderNotificationEventListener`](../src/main/java/com/jstudy/inout/order/event/OrderNotificationEventListener.java) · [`NotificationEventListener`](../src/main/java/com/jstudy/inout/notification/service/NotificationEventListener.java) / **테스트**: [`StockConcurrencyTest`](../src/test/java/com/jstudy/inout/stock/service/StockConcurrencyTest.java)

### ■ 문제 현상 (Issue)
- 메일 서버가 느리면 승인 응답도 늦어졌고, 메일 발송이 실패하면 승인까지 롤백됐습니다.
- 이후 화면 알림을 붙이자, 100건 동시 승인 테스트가 DB 연결을 30초 기다리다 실패했습니다.

### ■ 원인 분석 (Cause)
- 메일을 승인 트랜잭션 안에서 같은 스레드로 보내고 있었습니다.
- 알림은 커밋 이후(`AFTER_COMMIT`)에 저장했지만, 이때도 요청 스레드는 원래 DB 연결을 아직 쥐고 있었습니다. 새 트랜잭션이 연결을 하나 더 요구하면서, 요청들이 연결 10개를 모두 쥔 채 서로 기다렸습니다.

### ■ 해결 방법 (Solution)
- 승인은 이벤트만 남기고, 메일은 커밋이 끝난 뒤(`@TransactionalEventListener(AFTER_COMMIT)`) 별도 스레드(`@Async`)에서 보냅니다.
- 알림 저장도 `@Async`로 옮겨, 요청 스레드가 커밋 후 바로 연결을 돌려주게 했습니다.
- 검증: `StockConcurrencyTest`가 다시 통과했고, 알림의 `@Async`를 빼면 같은 오류로 실패하는 것을 확인했습니다.

---

## 6. 같은 실패가 API마다 다른 상태 코드로 응답하던 문제

**코드**: [`ErrorCode`](../src/main/java/com/jstudy/inout/common/exception/ErrorCode.java) · [`GlobalExceptionHandler`](../src/main/java/com/jstudy/inout/common/config/handler/GlobalExceptionHandler.java) / **테스트**: [`ErrorCodeTest`](../src/test/java/com/jstudy/inout/common/exception/ErrorCodeTest.java) · [`SecurityPathAclSmokeTest`](../src/test/java/com/jstudy/inout/common/config/SecurityPathAclSmokeTest.java)

### ■ 문제 현상 (Issue)
- 로그인 실패 응답의 `resultCode`가 `null`이었고, 권한이 없는 요청이 403이 아니라 500으로 나갔습니다.
- 이메일 중복처럼 이미 있는 데이터와 충돌하는 요청도 409가 아니라 400으로 나갔습니다.

### ■ 원인 분석 (Cause)
- 상태 코드·`resultCode`·문구를 호출하는 곳마다 직접 적었고, 실패를 알리는 방식도 반환값과 여러 예외로 나뉘어 있었습니다.
- 로그인 실패 응답은 이름이 같은 메서드가 둘 있어, 데이터 자리에 넣으려던 `null`이 `resultCode` 자리로 들어갔습니다.
- `@PreAuthorize`의 거부는 컨트롤러 호출 단계에서 발생하는데, 이를 처리하는 곳이 없어 일반 오류(500)로 처리됐습니다.

### ■ 해결 방법 (Solution)
- `ErrorCode` Enum 한 곳에 상태·`resultCode`·기본 문구를 정의하고, 업무 예외는 `ErrorCode`로만 만들 수 있게 했습니다.
- 실패는 모두 예외로 알리도록 통일하고, 실패를 반환값에 담던 `ServiceResult`를 삭제했습니다. 실패를 반환값으로 알리면 메서드가 정상 종료로 처리되어, 앞에서 저장한 데이터가 커밋될 수 있기 때문입니다.
- 권한 거부를 403으로 응답하는 처리를 추가했습니다.
- 검증: `ErrorCodeTest`가 모든 오류 코드의 상태 범위와 문구 규칙을 검사하고, `SecurityPathAclSmokeTest`가 권한 거부 응답을 확인합니다.

---

## 7. 승인 대기 계정이 로그인하면 "비밀번호가 틀렸다"고 나오던 문제

**코드**: [`SecurityConfig`](../src/main/java/com/jstudy/inout/common/config/SecurityConfig.java) · [`CustomUserDetailsService`](../src/main/java/com/jstudy/inout/common/auth/service/CustomUserDetailsService.java) / **테스트**: [`SignupApprovalFlowTest`](../src/test/java/com/jstudy/inout/common/auth/service/SignupApprovalFlowTest.java)

### ■ 문제 현상 (Issue)
- 가입 승인 대기·휴직·퇴사 계정으로 로그인하면, 상태 안내가 아니라 비밀번호가 틀렸다는 문구가 나왔습니다.
- 로그인 실패 횟수도 함께 올라가, 승인을 기다리며 몇 번 시도하면 계정이 잠길 수 있었습니다.

### ■ 원인 분석 (Cause)
- 계정 상태 때문에 던진 `DisabledException`을 Spring Security가 `InternalAuthenticationServiceException`으로 감싸서 올렸습니다.
- `DisabledException`을 잡는 코드는 있었지만 한 번도 실행되지 않았습니다. 단위 테스트는 가짜 객체가 `DisabledException`을 직접 던지게 해서 통과하고 있었습니다.

### ■ 해결 방법 (Solution)
- 처음에는 감싼 예외에서 원래 예외를 꺼내 계정 상태에 맞는 안내를 돌려주었습니다. 하지만 비밀번호가 틀려도 승인 대기·휴직 여부가 보이는 문제가 남았습니다.
- 그래서 잠김 → 비밀번호 → 재직 상태 순서로 확인하도록 바꿨습니다. 비밀번호가 맞을 때만 상태를 안내하고, 이때는 실패 횟수를 올리지 않습니다. 틀리면 없는 계정과 똑같이 답합니다.
- 검증: `SignupApprovalFlowTest`. 가짜 객체 없이 실제 인증 경로로 승인 전 403, 승인 후 로그인 성공, 틀린 비밀번호에는 상태가 드러나지 않는 것을 확인했습니다. 순서를 되돌리면 테스트가 실패합니다.

---

## 8. 본사 AI 발주 초안이 2억 8천만 원으로 나오던 문제

**코드**: [`ReorderPlanner`](../src/main/java/com/jstudy/inout/ai/service/ReorderPlanner.java) / **테스트**: [`ReorderPlannerTest`](../src/test/java/com/jstudy/inout/ai/service/ReorderPlannerTest.java) · [`ShippedToStoresQueryTest`](../src/test/java/com/jstudy/inout/order/repository/ShippedToStoresQueryTest.java)

### ■ 문제 현상 (Issue)
- [AI 발주 초안 생성]을 누르자 상품 32종 전부, 합계 283,503,000원짜리 초안이 생겼고, 화면에는 "AI 자동 발주"라고 나왔습니다.
- 매장 규모에 비해 금액이 현실적이지 않아 계산 근거를 의심했습니다.

### ■ 원인 분석 (Cause)
- 수요를 셀 때 창고 조정 기록까지 매장 출고로 계산되었습니다.
- 계산식이 지금 재고를 빼지 않았습니다.
- AI 답이 길이 한도에서 잘려 규칙 계산으로 넘어갔는데, 초안에는 여전히 "AI"라고 적혔습니다.

### ■ 해결 방법 (Solution)
- 수요는 본사가 승인해 매장으로 내보낸 수량만 세도록 바꿨습니다.
- 수량은 `(안전재고 + 입고까지 나갈 양) − (지금 재고 + 이미 주문한 수량)`으로 계산합니다. 입고까지 나갈 양은 최근 7일 출고량으로 추정합니다.
- AI 수량이 계산값의 2배를 넘으면 계산값으로 바꿉니다.
- 규칙 계산으로 넘어가면 초안에 `[규칙 계산]`이라고 표시합니다.
- 검증: `ReorderPlannerTest`, `ShippedToStoresQueryTest`. 계산식과 쿼리를 예전으로 되돌리면 각각 실패하는 것을 확인했습니다. 다시 만든 초안은 11종, 약 275만 원이었습니다.

---

*전체 트러블슈팅 기록은 [`TROUBLESHOOTING.md`](TROUBLESHOOTING.md)에 자세히 정리해 두었습니다.*
