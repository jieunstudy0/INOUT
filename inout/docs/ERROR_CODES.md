# 오류 코드 전체 목록

> 실패 응답의 상태 번호·resultCode·기본 문구는 모두 `common/exception/ErrorCode.java` 한곳에 있다. 이 문서는 그 목록을 상태 번호별로 정리한 것이다 (2026-12-28 기준 160개: 400번대 138개, 500번대 22개).
> 코드를 추가·삭제하면 이 표도 함께 고친다. 문구 작성 규칙은 [study/ERROR_MESSAGE_GUIDE.md](study/ERROR_MESSAGE_GUIDE.md), 오류가 로그에 남는 방식은 [LOGGING_PLAN.md](LOGGING_PLAN.md)를 본다.

# 1부. 오류 번호를 나누는 기준

## 첫 자리: 누구 쪽 문제인가

HTTP 상태 번호의 뜻은 국제 표준(RFC 9110)으로 정해져 있다. 첫 자리를 보면 성격을 알 수 있다.

| 첫 자리 | 뜻 | 쉽게 말하면 |
|---|---|---|
| 2xx | 성공 | 요청대로 처리했다 |
| 4xx | **요청한 쪽 문제** | 보낸 요청이 틀렸거나, 권한이 없거나, 지금 상태에서는 안 되는 요청이다. **같은 요청을 다시 보내도 또 실패한다** |
| 5xx | **서버 쪽 문제** | 요청은 맞는데 서버가 처리하지 못했다. **잠시 뒤 다시 하면 될 수도 있고, 개발자가 고쳐야 할 수도 있다** |

- "예치금 잔액 부족"은 서버가 정상으로 확인하고 거절한 것이라 400번대다.
- "엑셀 파일을 만들다 서버에서 오류가 남"은 사용자가 잘못한 것이 없으니 500번대다.

## 뒤 두 자리: 어떤 이유인가

### 이 프로젝트에서 쓰는 400번대

| 번호 | 표준 이름 | 뜻 | 이 프로젝트의 예 |
|---|---|---|---|
| 400 | Bad Request | 요청 내용이 규칙에 맞지 않음 | 금액이 0 이하, 필수 칸이 비었음, 잔액 부족 |
| 401 | Unauthorized | **누구인지 모름** (로그인 안 됨, 토큰 만료) | 로그인 실패, 토큰 만료 |
| 403 | Forbidden | **누구인지는 아는데, 할 권한이 없음** | 다른 매장 데이터 접근, 잠긴 계정 |
| 404 | Not Found | 찾는 대상이 없음 | 없는 발주 번호, 없는 상품 |
| 405 | Method Not Allowed | 주소는 있는데 **요청 방식이 틀림** | 조회만 되는 주소에 삭제(DELETE)를 보냄 |
| 409 | Conflict | 지금 데이터 상태와 부딪힘 | 이미 처리된 요청, 중복 이메일, 그사이 다른 사람이 바꿈 |
| 429 | Too Many Requests | 너무 자주 요청함 | 인증번호를 연달아 요청, AI 질문을 너무 많이 보냄 |

401과 403은 헷갈리기 쉽다. 401의 표준 이름은 Unauthorized(권한 없음)지만 실제 뜻은 "로그인이 안 됨"이다.
- **401**: 당신이 누구인지 모르겠다 → 다시 로그인하면 해결된다.
- **403**: 누구인지는 아는데 이건 못 한다 → 다시 로그인해도 안 된다.

### 이 프로젝트에서 쓰는 500번대

| 번호 | 표준 이름 | 뜻 | 이 프로젝트의 예 |
|---|---|---|---|
| 500 | Internal Server Error | 서버 안에서 난 오류 | 처리하지 못한 오류, 파일 저장 실패, AI 응답 해석 실패 |
| 502 | Bad Gateway | 서버가 **다른 서비스에 물었는데 제대로 된 답을 못 받음** | 토스에서 결과를 받지 못함 |
| 503 | Service Unavailable | **지금은 쓸 수 없음** (꺼 둠, 설정 없음, 상대 서비스 장애) | Gemini·토스 키 없음, Gemini 연결 안 됨 |
| 504 | Gateway Timeout | 다른 서비스가 **제때 답하지 않음** | AI 답변 시간 초과 |

### 이 프로젝트에서 쓰지 않는 번호 (참고)

| 번호 | 뜻 | 쓰지 않는 이유 |
|---|---|---|
| 501 Not Implemented | 서버가 아예 지원하지 않는 기능 (예: 처리할 줄 모르는 요청 방식) | 만들지 않은 기능은 주소 자체가 없어 404가 나온다 |
| 422 Unprocessable Content | 형식은 맞는데 내용이 틀림 | 400으로 통일했다 |
| 423 Locked | 잠긴 대상 | 잠긴 계정은 403으로 처리한다 |

## 이 프로젝트에서 번호를 정하는 방식

- 새 실패 상황이 생기면 개발자가 `ErrorCode`에 `상수 이름(번호, "문구")`로 직접 적는다. 번호를 정하는 프로그램은 없고, 사람이 위의 표준 뜻을 보고 고른다.
- 상수 이름이 그대로 응답의 `resultCode`가 된다. 화면은 상태 번호가 아니라 `resultCode`로 나눠 처리한다 (`frontend/src/utils/resultCodes.js`, `api/apiClient.js`의 `RESULT_CODE_ACTIONS`). 그래서 **상수 이름을 바꾸면 화면 동작이 조용히 사라진다.**
- **400과 409를 나누는 기준**: 보낸 값이 틀렸으면 400, 값은 맞는데 지금 데이터 상태와 부딪히면 409다. 예전에는 발주·배송·근로계약서·수정 요청의 상태가 맞지 않을 때 400, 실사표는 409로 달랐는데 409로 통일했다 (2026-12-28). `ErrorCodeTest`가 "현재 상태에서는 처리할 수 없는"으로 시작하는 문구는 409인지 검사한다.
  - 재고·잔액·한도 부족은 예외로 400을 쓴다. 409로 볼 수도 있지만, 화면은 `resultCode`로 구분하므로 지금은 그대로 두었다.

| 비슷한 상황 | 붙은 번호 |
|---|---|
| 발주 상태가 맞지 않음 (`INVALID_ORDER_STATUS`) | 409 |
| 실사표 상태가 맞지 않음 (`STOCK_COUNT_INVALID_STATUS`) | 409 |
| 재고 부족 (`STOCK_SHORTAGE`) | 400 (지금 데이터와 부딪히는 것이라 409로 볼 수도 있다) |

- 코드가 미처 처리하지 못한 오류(`NullPointerException`, DB 교착 상태 등)는 `GlobalExceptionHandler`가 잡아 `INTERNAL_ERROR` 하나로 응답한다. 진짜 종류는 로그의 스택 트레이스에만 있다. 단, 동시 처리 충돌(잠금 실패·버전 충돌)은 `CONCURRENCY_ERROR`(409)로 바꿔 응답한다.

# 2부. ErrorCode 전체 목록

분야는 쓰임에 맞춰 묶은 것이다. 파일 안의 주석 구분과 조금 다를 수 있다 (예: 이메일 인증번호는 파일에서 '연차' 주석 아래에 있지만 '회원·인증'으로 묶었다).

## 400 요청 내용이 규칙에 맞지 않음 (63개)

| 분야 | 코드 | 문구 |
|---|---|---|
| 공통 | `BAD_REQUEST_FORMAT` | 요청 형식이 올바르지 않습니다. 화면을 새로고침한 뒤 다시 시도해 주세요. (꼭 필요한 값이 빠짐·값 형식이 틀림·본문 JSON이 깨짐) |
| 공통 | `INVALID_SCALE` | 허용되지 않는 생성 배율입니다. |
| 공통 | `VALIDATION_ERROR` | 입력 데이터에 유효성 오류가 있습니다. |
| 회원·인증 | `CURRENT_PASSWORD_MISMATCH` | 현재 비밀번호가 일치하지 않습니다. |
| 회원·인증 | `EXPIRED_LINK` | 링크 유효 시간(30분)이 만료되었습니다. 다시 시도해 주세요. |
| 회원·인증 | `INVALID_LINK` | 유효하지 않은 재설정 링크입니다. |
| 회원·인증 | `PASSWORD_CONFIRM_MISMATCH` | 비밀번호 확인이 일치하지 않습니다. |
| 회원·인증 | `PASSWORD_MISMATCH` | 비밀번호가 일치하지 않습니다. |
| 회원·인증 | `REFRESH_TOKEN_REQUIRED` | 리프레시 토큰이 필요합니다. |
| 회원·인증 | `SELF_ADMIN_CHANGE_FORBIDDEN` | 본인 계정의 관리자 권한을 빼거나 재직 상태를 바꿀 수 없습니다. |
| 회원·인증 | `STATUS_REQUIRED` | 변경할 계정 상태를 선택해 주세요. |
| 회원·인증 | `EMAIL_CODE_INVALID` | 인증번호가 맞지 않습니다. |
| 회원·인증 | `EMAIL_CODE_EXPIRED` | 인증번호를 더 쓸 수 없습니다. 인증번호를 다시 받아 주세요. |
| 회원·인증 | `EMAIL_NOT_VERIFIED` | 이메일 인증이 끝났거나 시간이 지났습니다. 이메일을 다시 인증해 주세요. |
| 가입 승인 | `INVALID_SIGNUP_STATUS` | 가입 승인 때 재직 상태는 재직 또는 휴직만 고를 수 있습니다. |
| 가입 승인 | `INVALID_SIGNUP_ROLE` | 가입 승인 때 역할은 직원 또는 가맹점주만 고를 수 있습니다. |
| 가입 승인 | `HIRE_DATE_REQUIRED` | 입사일을 입력해 주세요. 아직 입사 전이면 입사 예정일을 적어 주세요. |
| 발주 | `EMPTY_ORDER` | 발주할 품목이 없습니다. |
| 발주 | `EMPTY_ORDER_ITEMS` | 처리할 품목이 없습니다. |
| 발주 | `EMPTY_SELECTION` | 선택된 상품이 없습니다. |
| 발주 | `INVALID_DUE_DATE` | 배송 요청 기한은 내일부터 90일 안의 날짜로 정해 주세요. |
| 발주 | `INVALID_ITEM_LINE` | 품목 ID와 수량(1 이상)이 필요합니다. |
| 발주 | `WAITING_ROLLBACK_FORBIDDEN` | 대기 상태로 되돌릴 수 없습니다. |
| 재고·상품 | `FILE_EMPTY` | 업로드할 파일이 없습니다. |
| 재고·상품 | `STOCK_COUNT_EMPTY` | 실재고가 입력된 품목이 없습니다. 한 개 이상 입력해 주세요. |
| 재고·상품 | `STOCK_COUNT_LINE_MISMATCH` | 실사표에 없는 품목이 포함되어 있습니다. |
| 재고·상품 | `STOCK_COUNT_RECEIPT_NOT_APPLICABLE` | 영수증 값으로 바꿀 수 없는 품목입니다. 새로고침 후 다시 확인해 주세요. |
| 재고·상품 | `VENDOR_INVALID` | 협력사·공장 정보를 확인해 주세요. |
| 재고·상품 | `STOCK_SHORTAGE` | 재고가 부족합니다. |
| 재고·상품 | `STORE_STOCK_SHORTAGE` | 매장 재고가 부족합니다. |
| 본사 입고 | `HQ_PURCHASE_INVALID` | 입고 요청 내용을 확인해 주세요. |
| 매출 | `INVALID_SALES_PERIOD` | 기간을 다시 골라 주세요. 시작일이 종료일보다 늦을 수 없고, 한 번에 1년까지 볼 수 있습니다. |
| 예치금 | `DAILY_DEPOSIT_LIMIT_EXCEEDED` | 1일 예치금 사용 한도를 초과했습니다. |
| 예치금 | `INSUFFICIENT_BALANCE` | 예치금 잔액이 부족합니다. 충전 후 다시 시도해 주세요. |
| 예치금 | `INVALID_AMOUNT` | 금액은 0보다 커야 합니다. |
| 예치금 | `CHARGE_REASON_REQUIRED` | 충전이 필요한 사유를 입력해 주세요. |
| 예치금 | `INVALID_DAILY_DEPOSIT_LIMIT` | 1일 예치금 한도는 0 이상이어야 합니다. |
| 예치금 | `ADJUST_REASON_REQUIRED` | 신청 금액과 다르게 승인하려면 조정 사유를 입력해야 합니다. |
| 카드 결제 | `CARD_PAYMENT_AMOUNT_MISMATCH` | 결제 금액이 주문 금액과 다릅니다. 충전 창에서 다시 시작해 주세요. |
| 카드 결제 | `CARD_PAYMENT_FAILED` | 카드 결제를 완료하지 못했습니다. 카드에서 돈은 빠져나가지 않았습니다. |
| 카드 결제 | `CARD_CANCEL_AMOUNT_INVALID` | 취소할 수 있는 금액을 넘었습니다. 남은 결제 금액 안에서 다시 입력해 주세요. |
| 카드 결제 | `CARD_CANCEL_REASON_REQUIRED` | 취소 사유를 입력해야 합니다. |
| 카드 결제 | `CARD_CANCEL_FAILED` | 결제사가 카드 결제 취소를 거절했습니다. 줄였던 예치금은 되돌렸습니다. |
| 배송 | `INVALID_RECEIVED_QUANTITY` | 수령 수량은 0개 이상, 발주 수량 이하로 입력해 주세요. |
| 배송 | `INVALID_RESEND_QUANTITY` | 보충 수량은 0개 이상, 남은 부족 수량 이하로 입력해 주세요. |
| 배송 | `INVALID_TRACKING_NUMBER` | 운송장 번호는 필수입니다. |
| 배송 | `ORDER_SHIPPING_SNAPSHOT_MISSING` | 발주에 저장된 배송 정보가 없습니다. |
| 문의 | `INVALID_COMMENT_DEPTH` | 답댓글에는 답댓글을 달 수 없습니다. |
| 연차 | `INVALID_LEAVE_PERIOD` | 시작일은 종료일보다 늦을 수 없습니다. |
| 연차 | `INVALID_LEAVE_STATUS` | 허용되지 않은 처리 상태입니다. |
| 연차 | `REJECT_REASON_REQUIRED` | 반려 사유를 입력해야 합니다. |
| 연차 | `HOLD_REASON_REQUIRED` | 보류 사유를 입력해야 합니다. |
| 근로계약서 | `CONTRACT_AGREE_REQUIRED` | 계약 내용 확인과 본사 열람에 동의해야 서명할 수 있습니다. |
| 근로계약서 | `CONTRACT_NOT_CHANGED` | 바뀐 내용이 없습니다. |
| 근로계약서 | `CONTRACT_REASON_REQUIRED` | 사유를 입력해 주세요. |
| 근로계약서 | `INVALID_CONTRACT_TERMS` | 근로계약서에 고쳐야 할 내용이 있습니다. |
| 근로계약서 | `INVALID_SIGNATURE` | 서명을 다시 그려 주세요. |
| 수정 요청 | `INVALID_REQUEST_TARGET` | 요청 대상을 찾을 수 없습니다. 다시 선택해 주세요. |
| 수정 요청 | `INVALID_ISSUE_QUANTITY` | 배송 이상 품목과 수량을 다시 확인해 주세요. |
| 파일 | `FILE_TOO_LARGE` | 파일은 10MB 이하로 올려 주세요. |
| 파일 | `INVALID_FILE_EXTENSION` | 허용되지 않는 파일 형식입니다. |
| 파일 | `INVALID_FILE_NAME` | 파일 이름이 유효하지 않습니다. |
| 파일 | `INVALID_FILE_PATH` | 잘못된 파일 경로입니다. |

## 401 누구인지 모름 (4개)

| 분야 | 코드 | 문구 |
|---|---|---|
| 회원·인증 | `AUTH_401` | 인증 정보가 유효하지 않습니다. 로그인이 필요합니다. |
| 회원·인증 | `LOGIN_FAILED` | 아이디 또는 비밀번호가 일치하지 않습니다. |
| 회원·인증 | `TOKEN_EXPIRED` | 만료된 토큰입니다. 다시 로그인해주세요. |
| 회원·인증 | `UNAUTHORIZED` | 인증 정보가 유효하지 않습니다. |

## 403 누구인지는 아는데 권한이 없음 (8개)

| 분야 | 코드 | 문구 |
|---|---|---|
| 공통 | `CROSS_STORE_FORBIDDEN` | 소속 매장의 정보만 처리할 수 있습니다. |
| 공통 | `FORBIDDEN` | 해당 작업을 수행할 권한이 없습니다. |
| 공통 | `NOT_OWNER` | 본인의 정보만 처리할 수 있습니다. |
| 회원·인증 | `ACCOUNT_DISABLED` | 비활성 계정입니다. 로그인이 불가합니다. |
| 회원·인증 | `ACCOUNT_LOCKED` | 계정이 잠겼습니다. 관리자에게 문의해주세요. |
| 회원·인증 | `AUTH_403` | 접근 권한이 없습니다. |
| 회원·인증 | `STORE_REQUIRED` | 소속 매장 정보가 없습니다. |
| 예치금 | `OWNER_APPROVAL_REQUIRED` | 직원 기안은 점주가 승인·결제한 뒤에만 본사로 전달됩니다. 예치금 결제는 점주 화면에서 진행해 주세요. |

## 404 찾는 대상이 없음 (29개)

| 분야 | 코드 | 문구 |
|---|---|---|
| 공통 | `ENDPOINT_NOT_FOUND` | 요청한 주소를 찾을 수 없습니다. (없는 주소나 없는 사진 파일) |
| 회원·인증 | `ADMIN_NOT_FOUND` | 관리자 정보를 찾을 수 없습니다. |
| 회원·인증 | `STORE_NOT_FOUND` | 매장 정보를 찾을 수 없습니다. |
| 회원·인증 | `USER_NOT_FOUND` | 사용자 정보를 찾을 수 없습니다. |
| 발주 | `CART_ITEM_NOT_FOUND` | 장바구니 항목을 찾을 수 없습니다. |
| 발주 | `ORDER_DETAIL_NOT_FOUND` | 해당 발주에 속한 상세 항목을 찾을 수 없습니다. |
| 발주 | `ORDER_NOT_FOUND` | 발주 정보를 찾을 수 없습니다. |
| 재고·상품 | `CATEGORY_NOT_FOUND` | 카테고리 정보를 찾을 수 없습니다. |
| 재고·상품 | `ITEM_NOT_FOUND` | 상품 정보를 찾을 수 없습니다. |
| 재고·상품 | `STOCK_COUNT_NO_TARGET` | 지금은 실사가 필요한 상품이 없습니다. |
| 재고·상품 | `VENDOR_NOT_FOUND` | 협력사 정보를 찾을 수 없습니다. |
| 재고·상품 | `STOCK_COUNT_SHEET_NOT_FOUND` | 실사표를 찾을 수 없습니다. |
| 재고·상품 | `STORE_STOCK_NOT_FOUND` | 매장 재고 정보를 찾을 수 없습니다. |
| 예치금 | `ACCOUNT_NOT_FOUND` | 예치금 계좌를 찾을 수 없습니다. |
| 예치금 | `DEPOSIT_HISTORY_NOT_FOUND` | 예치금 거래 내역을 찾을 수 없습니다. |
| 예치금 | `REQUEST_NOT_FOUND` | 충전 요청을 찾을 수 없습니다. |
| 카드 결제 | `CARD_CHARGE_NOT_FOUND` | 카드 충전 주문을 찾을 수 없습니다. |
| 카드 결제 | `CARD_CANCEL_NOT_FOUND` | 카드 충전 취소 요청을 찾을 수 없습니다. |
| 배송 | `DELIVERY_NOT_FOUND` | 배송 정보를 찾을 수 없습니다. |
| 문의 | `COMMENT_NOT_FOUND` | 댓글을 찾을 수 없습니다. |
| 문의 | `INQUIRY_NOT_FOUND` | 문의글을 찾을 수 없습니다. |
| 연차 | `LEAVE_NOT_FOUND` | 연차 신청 정보를 찾을 수 없습니다. |
| 연차 | `LEAVE_DRAFT_NOT_FOUND` | 임시저장한 신청서가 없습니다. 이미 신청했거나 삭제한 신청서입니다. |
| 연차 | `PROCESSOR_NOT_FOUND` | 처리자 정보를 찾을 수 없습니다. |
| 근로계약서 | `CONTRACT_NOT_FOUND` | 근로계약서를 찾을 수 없습니다. |
| 수정 요청 | `CHANGE_REQUEST_NOT_FOUND` | 수정 요청을 찾을 수 없습니다. |
| 파일 | `FILE_NOT_FOUND` | 첨부파일을 찾을 수 없습니다. |
| 알림 | `NOTIFICATION_NOT_FOUND` | 알림을 찾을 수 없습니다. |
| AI | `AI_CONVERSATION_NOT_FOUND` | 대화를 찾을 수 없습니다. 새 대화로 시작해 주세요. |

## 409 지금 데이터 상태와 부딪힘 (30개)

| 분야 | 코드 | 문구 |
|---|---|---|
| 공통 | `ALREADY_PROCESSED` | 이미 처리된 요청입니다. |
| 공통 | `CONCURRENCY_ERROR` | 이미 다른 요청에 의해 처리되었습니다. 새로고침 후 다시 시도해주세요. |
| 회원·인증 | `ALREADY_COMPLETED` | 이미 온보딩이 완료된 계정입니다. |
| 회원·인증 | `DUPLICATE_EMAIL` | 이미 사용 중인 이메일입니다. |
| 회원·인증 | `LAST_ADMIN_REQUIRED` | 로그인할 수 있는 관리자가 한 명 이상 남아 있어야 합니다. |
| 발주 | `ALREADY_PROCESSED_DETAIL` | 이미 처리된 발주 상세 항목은 상태를 변경할 수 없습니다. |
| 발주 | `DUPLICATE_ORDER_DRAFT` | 같은 매장에서 이미 보낸 발주와 겹치는 상품이 있습니다. 내용을 확인한 뒤 다시 신청해 주세요. |
| 발주 | `ORDER_CHANGED` | 그사이 점주가 발주 수량을 바꿨습니다. 바뀐 내용을 확인한 뒤 다시 처리해 주세요. |
| 재고·상품 | `ALREADY_DELETED` | 이미 삭제된 상품입니다. |
| 재고·상품 | `DUPLICATE_ITEM_NAME` | 이미 등록된 상품명입니다. |
| 재고·상품 | `STOCK_COUNT_INVALID_STATUS` | 현재 상태에서는 처리할 수 없는 실사표입니다. 새로고침 후 다시 확인해 주세요. |
| 재고·상품 | `STOCK_COUNT_NEGATIVE_RESULT` | 반영하면 재고가 0보다 작아지는 상품이 있어 승인할 수 없습니다. |
| 재고·상품 | `STOCK_COUNT_RECEIPT_EXISTS` | 이미 영수증 사진이 있는 실사표입니다. 새로고침 후 다시 확인해 주세요. |
| 재고·상품 | `VENDOR_DUPLICATE` | 같은 이름의 협력사나 공장이 이미 있습니다. |
| 예치금 | `DEPOSIT_CHARGE_ALREADY_LINKED` | 이 충전 요청은 이미 다른 충전과 연결돼 있습니다. 그 충전이 끝나거나 반려된 뒤에 다시 해 주세요. |
| 카드 결제 | `CARD_CANCEL_ALREADY_REQUESTED` | 이 결제에는 처리 중인 취소 요청이 있습니다. 결과가 나온 뒤 다시 요청해 주세요. |
| 카드 결제 | `CARD_CANCEL_IN_PROGRESS` | 결제사에 보낸 카드 취소의 결과를 기다리고 있습니다. 1분쯤 뒤에 상세 화면을 새로고침해 확인해 주세요. |
| 배송 | `ALREADY_RECEIVED` | 이미 수령 확인된 배송입니다. |
| 배송 | `RESEND_IN_PROGRESS` | 이미 부족분을 보충 발송 중입니다. 매장이 받은 뒤 다시 보내 주세요. |
| 연차 | `LEAVE_PERIOD_OVERLAP` | 이미 신청된 연차 기간과 겹칩니다. |
| 연차 | `LEAVE_DRAFT_LIMIT` | 임시저장은 20건까지 할 수 있습니다. 쓰지 않는 신청서를 지워 주세요. |
| 근로계약서 | `CONTRACT_ALREADY_SIGNED` | 이미 서명한 근로계약서입니다. |
| 근로계약서 | `CONTRACT_IN_PROGRESS` | 아직 끝나지 않은 근로계약서가 있습니다. 먼저 마무리하거나 취소해 주세요. |
| 근로계약서 | `CONTRACT_REVISION_CHANGED` | 그사이 계약 내용이 바뀌었습니다. 바뀐 내용을 다시 확인해 주세요. |
| AI | `AI_DRAFT_ALREADY_EXISTS` | 이미 AI 초안이 생성된 문의입니다. |
| 발주 | `INVALID_ORDER_STATUS` | 현재 상태에서는 처리할 수 없는 발주입니다. |
| 발주 | `NOT_PAID_ORDER` | 결제가 완료되지 않은 발주 건입니다. |
| 배송 | `INVALID_DELIVERY_STATUS` | 현재 상태에서는 처리할 수 없는 배송입니다. |
| 근로계약서 | `INVALID_CONTRACT_STATUS` | 현재 상태에서는 처리할 수 없는 근로계약서입니다. |
| 수정 요청 | `INVALID_REQUEST_STATUS` | 바꿀 수 없는 요청 상태입니다. |

## 405 요청 방식이 틀림 (1개)

| 분야 | 코드 | 문구 |
|---|---|---|
| 공통 | `METHOD_NOT_ALLOWED` | 지원하지 않는 요청 방식입니다. (GET만 되는 주소에 DELETE를 보낸 경우 등) |

## 429 너무 자주 요청함 (3개)

| 분야 | 코드 | 문구 |
|---|---|---|
| 회원·인증 | `EMAIL_CODE_TOO_SOON` | 인증번호를 방금 보냈습니다. 잠시 후 다시 요청해 주세요. |
| 회원·인증 | `EMAIL_CODE_LIMIT` | 인증번호를 너무 많이 요청했습니다. 1시간 뒤에 다시 시도해 주세요. |
| AI | `AI_AGENT_RATE_LIMITED` | 질문을 너무 많이 보냈습니다. 잠시 후 다시 시도해 주세요. |

## 500 서버 안에서 난 오류 (15개)

| 분야 | 코드 | 문구 |
|---|---|---|
| 공통 | `INTERNAL_ERROR` | 서버 내부에서 예상치 못한 오류가 발생했습니다. 잠시 후 다시 시도해 주세요. (처리하지 못한 모든 오류가 이 코드로 나간다) |
| 공통 | `MASS_DATA_SCHEMA_ERROR` | 더미 데이터 생성에 필요한 테이블 정보를 조회하지 못했습니다. (개발용) |
| 회원·인증 | `ROLE_NOT_FOUND` | 권한 정보를 찾을 수 없습니다. 관리자에게 문의해 주세요. |
| 발주 | `EXCEL_ERROR` | 엑셀 파일 생성 중 오류가 발생했습니다. |
| 카드 결제 | `CARD_CHARGE_REFLECT_FAILED` | 결제는 승인됐지만 예치금에 더하지 못해 결제를 취소했습니다. 잠시 후 다시 충전해 주세요. |
| 배송 | `WAYBILL_INTERRUPTED` | 운송장 발급이 중단되었습니다. |
| 파일 | `FILE_DOWNLOAD_ERROR` | 첨부파일 다운로드 중 오류가 발생했습니다. |
| 파일 | `FILE_UPLOAD_ERROR` | 파일 업로드 중 오류가 발생했습니다. |
| AI | `AI_DESERIALIZE_ERROR` | AI 추천 데이터 파싱에 실패했습니다. |
| AI | `AI_EXECUTION_ERROR` | AI 분석 처리 중 내부 오류가 발생했습니다. |
| AI | `AI_INTERRUPTED` | AI 분석 요청이 중단되었습니다. |
| AI | `AI_INVALID_RESPONSE` | AI 응답 형식이 올바르지 않습니다. 잠시 후 다시 시도해 주세요. |
| AI | `AI_PARSE_ERROR` | AI 응답을 처리하지 못했습니다. 잠시 후 다시 시도해 주세요. |
| AI | `AI_SERVICE_ERROR` | AI 분석 중 오류가 발생했습니다. |
| AI | `SYSTEM_ADMIN_MISSING` | 시스템 관리자 계정이 없어 자동 발주를 처리할 수 없습니다. 관리자에게 문의해 주세요. |

## 502 다른 서비스에서 제대로 된 답을 못 받음 (1개)

| 분야 | 코드 | 문구 |
|---|---|---|
| 카드 결제 | `PAYMENT_GATEWAY_ERROR` | 결제 서비스에서 결과를 받지 못했습니다. 잠시 후 [결제 다시 확인]을 눌러 주세요. |

## 503 지금은 쓸 수 없음 (4개)

| 분야 | 코드 | 문구 |
|---|---|---|
| 카드 결제 | `PAYMENT_NOT_CONFIGURED` | 카드 결제가 설정되지 않아 사용할 수 없습니다. 본사에 문의해 주세요. |
| AI | `AI_AGENT_DISABLED` | AI 어시스턴트를 지금은 사용할 수 없습니다. |
| AI | `AI_API_ERROR` | AI 서비스에 연결할 수 없습니다. 잠시 후 다시 시도해 주세요. |
| AI | `AI_NOT_CONFIGURED` | AI 서비스가 설정되지 않아 사용할 수 없습니다. 관리자에게 문의해 주세요. |

## 504 다른 서비스가 제때 답하지 않음 (2개)

| 분야 | 코드 | 문구 |
|---|---|---|
| AI | `AI_AGENT_TIMEOUT` | 답변이 오래 걸려 멈췄습니다. 잠시 후 다시 시도해 주세요. |
| AI | `AI_TIMEOUT` | AI 분석 요청이 시간 초과되었습니다. 잠시 후 다시 시도해 주세요. |

---

## 한눈에 보기

| 번호 | 개수 | 로그에 남는 모양 |
|---|---|---|
| 400·401·403·404·409·429 | 136개 | `업무 거절`, `인증 거절`, `권한 거절` (INFO, 다른 매장 접근·403은 WARN). 오류 코드 이름만 남고 문구는 남기지 않는다 |
| 400(`BAD_REQUEST_FORMAT`)·405 | 2개 | `잘못된 요청: 코드 (칸 이름 또는 요청 방식)` INFO. 넣은 값은 남기지 않는다 |
| 500 | 15개 | `서버 오류` ERROR + 원래 원인(스택 트레이스) |
| 502·503·504 | 7개 | `외부 서비스·설정 문제` WARN. 원래 원인이 있을 때만 스택 트레이스를 함께 남긴다 |
