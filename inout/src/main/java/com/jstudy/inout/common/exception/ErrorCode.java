package com.jstudy.inout.common.exception;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 실패 응답의 resultCode·HTTP 상태·기본 문구를 한곳에 정의한다.
 * 상수 이름이 그대로 resultCode가 되며, 문구 작성 규칙은 docs/study/ERROR_MESSAGE_GUIDE.md를 따른다.
 */
@Getter
@RequiredArgsConstructor
public enum ErrorCode {

    // 공통
    ALREADY_PROCESSED(409, "이미 처리된 요청입니다."),
    BAD_REQUEST_FORMAT(400, "요청 형식이 올바르지 않습니다. 화면을 새로고침한 뒤 다시 시도해 주세요."),
    CONCURRENCY_ERROR(409, "이미 다른 요청에 의해 처리되었습니다. 새로고침 후 다시 시도해주세요."),
    CROSS_STORE_FORBIDDEN(403, "소속 매장의 정보만 처리할 수 있습니다."),
    ENDPOINT_NOT_FOUND(404, "요청한 주소를 찾을 수 없습니다."),
    FORBIDDEN(403, "해당 작업을 수행할 권한이 없습니다."),
    INTERNAL_ERROR(500, "서버 내부에서 예상치 못한 오류가 발생했습니다. 잠시 후 다시 시도해 주세요."),
    INVALID_SCALE(400, "허용되지 않는 생성 배율입니다."),
    MASS_DATA_SCHEMA_ERROR(500, "더미 데이터 생성에 필요한 테이블 정보를 조회하지 못했습니다."),
    METHOD_NOT_ALLOWED(405, "지원하지 않는 요청 방식입니다."),
    NOT_OWNER(403, "본인의 정보만 처리할 수 있습니다."),
    VALIDATION_ERROR(400, "입력 데이터에 유효성 오류가 있습니다."),

    // 회원·인증
    ACCOUNT_DISABLED(403, "비활성 계정입니다. 로그인이 불가합니다."),
    ACCOUNT_LOCKED(403, "계정이 잠겼습니다. 관리자에게 문의해주세요."),
    ADMIN_NOT_FOUND(404, "관리자 정보를 찾을 수 없습니다."),
    ALREADY_COMPLETED(409, "이미 온보딩이 완료된 계정입니다."),
    AUTH_401(401, "인증 정보가 유효하지 않습니다. 로그인이 필요합니다."),
    AUTH_403(403, "접근 권한이 없습니다."),
    CURRENT_PASSWORD_MISMATCH(400, "현재 비밀번호가 일치하지 않습니다."),
    DEMO_PASSWORD_LOCKED(403, "여러 사람이 함께 쓰는 데모 계정이라 비밀번호를 바꿀 수 없습니다."),
    DUPLICATE_EMAIL(409, "이미 사용 중인 이메일입니다."),
    EXPIRED_LINK(400, "링크 유효 시간(30분)이 만료되었습니다. 다시 시도해 주세요."),
    INVALID_LINK(400, "유효하지 않은 재설정 링크입니다."),
    LAST_ADMIN_REQUIRED(409, "로그인할 수 있는 관리자가 한 명 이상 남아 있어야 합니다."),
    LOGIN_FAILED(401, "아이디 또는 비밀번호가 일치하지 않습니다."),
    PASSWORD_CONFIRM_MISMATCH(400, "비밀번호 확인이 일치하지 않습니다."),
    PASSWORD_MISMATCH(400, "비밀번호가 일치하지 않습니다."),
    REFRESH_TOKEN_REQUIRED(400, "리프레시 토큰이 필요합니다."),
    ROLE_NOT_FOUND(500, "권한 정보를 찾을 수 없습니다. 관리자에게 문의해 주세요."),
    SELF_ADMIN_CHANGE_FORBIDDEN(400, "본인 계정의 관리자 권한을 빼거나 재직 상태를 바꿀 수 없습니다."),
    STATUS_REQUIRED(400, "변경할 계정 상태를 선택해 주세요."),
    STORE_NOT_FOUND(404, "매장 정보를 찾을 수 없습니다."),
    STORE_REQUIRED(403, "소속 매장 정보가 없습니다."),
    TOKEN_EXPIRED(401, "만료된 토큰입니다. 다시 로그인해주세요."),
    UNAUTHORIZED(401, "인증 정보가 유효하지 않습니다."),
    USER_NOT_FOUND(404, "사용자 정보를 찾을 수 없습니다."),

    // 발주·장바구니
    ALREADY_PROCESSED_DETAIL(409, "이미 처리된 발주 상세 항목은 상태를 변경할 수 없습니다."),
    CART_ITEM_NOT_FOUND(404, "장바구니 항목을 찾을 수 없습니다."),
    DUPLICATE_ORDER_DRAFT(409, "같은 매장에서 이미 보낸 발주와 겹치는 상품이 있습니다. 내용을 확인한 뒤 다시 신청해 주세요."),
    EMPTY_ORDER(400, "발주할 품목이 없습니다."),
    EMPTY_ORDER_ITEMS(400, "처리할 품목이 없습니다."),
    EMPTY_SELECTION(400, "선택된 상품이 없습니다."),
    EXCEL_ERROR(500, "엑셀 파일 생성 중 오류가 발생했습니다."),
    INVALID_DUE_DATE(400, "배송 요청 기한은 내일부터 90일 안의 날짜로 정해 주세요."),
    INVALID_ITEM_LINE(400, "품목 ID와 수량(1 이상)이 필요합니다."),
    INVALID_ORDER_STATUS(409, "현재 상태에서는 처리할 수 없는 발주입니다."),
    NOT_PAID_ORDER(409, "결제가 완료되지 않은 발주 건입니다."),
    ORDER_CHANGED(409, "그사이 점주가 발주 수량을 바꿨습니다. 바뀐 내용을 확인한 뒤 다시 처리해 주세요."),
    ORDER_DETAIL_NOT_FOUND(404, "해당 발주에 속한 상세 항목을 찾을 수 없습니다."),
    ORDER_NOT_FOUND(404, "발주 정보를 찾을 수 없습니다."),
    WAITING_ROLLBACK_FORBIDDEN(400, "대기 상태로 되돌릴 수 없습니다."),

    // 재고·상품
    ALREADY_DELETED(409, "이미 삭제된 상품입니다."),
    CATEGORY_NOT_FOUND(404, "카테고리 정보를 찾을 수 없습니다."),
    DUPLICATE_ITEM_NAME(409, "이미 등록된 상품명입니다."),
    FILE_EMPTY(400, "업로드할 파일이 없습니다."),
    ITEM_NOT_FOUND(404, "상품 정보를 찾을 수 없습니다."),
    STOCK_COUNT_EMPTY(400, "실재고가 입력된 품목이 없습니다. 한 개 이상 입력해 주세요."),
    STOCK_COUNT_INVALID_STATUS(409, "현재 상태에서는 처리할 수 없는 실사표입니다. 새로고침 후 다시 확인해 주세요."),
    STOCK_COUNT_LINE_MISMATCH(400, "실사표에 없는 품목이 포함되어 있습니다."),
    STOCK_COUNT_NEGATIVE_RESULT(409, "반영하면 재고가 0보다 작아지는 상품이 있어 승인할 수 없습니다."),
    STOCK_COUNT_NO_TARGET(404, "지금은 실사가 필요한 상품이 없습니다."),
    STOCK_COUNT_RECEIPT_NOT_APPLICABLE(400, "영수증 값으로 바꿀 수 없는 품목입니다. 새로고침 후 다시 확인해 주세요."),
    STOCK_COUNT_RECEIPT_EXISTS(409, "이미 영수증 사진이 있는 실사표입니다. 새로고침 후 다시 확인해 주세요."),
    VENDOR_NOT_FOUND(404, "협력사 정보를 찾을 수 없습니다."),
    VENDOR_INVALID(400, "협력사·공장 정보를 확인해 주세요."),
    VENDOR_DUPLICATE(409, "같은 이름의 협력사나 공장이 이미 있습니다."),
    STOCK_COUNT_SHEET_NOT_FOUND(404, "실사표를 찾을 수 없습니다."),
    STOCK_SHORTAGE(400, "재고가 부족합니다."),
    STORE_STOCK_NOT_FOUND(404, "매장 재고 정보를 찾을 수 없습니다."),
    STORE_STOCK_SHORTAGE(400, "매장 재고가 부족합니다."),

    // 예치금·결제
    ACCOUNT_NOT_FOUND(404, "예치금 계좌를 찾을 수 없습니다."),
    DEPOSIT_HISTORY_NOT_FOUND(404, "예치금 거래 내역을 찾을 수 없습니다."),
    DAILY_DEPOSIT_LIMIT_EXCEEDED(400, "1일 예치금 사용 한도를 초과했습니다."),
    INSUFFICIENT_BALANCE(400, "예치금 잔액이 부족합니다. 충전 후 다시 시도해 주세요."),
    INVALID_AMOUNT(400, "금액은 0보다 커야 합니다."),
    CHARGE_REASON_REQUIRED(400, "충전이 필요한 사유를 입력해 주세요."),
    INVALID_DAILY_DEPOSIT_LIMIT(400, "1일 예치금 한도는 0 이상이어야 합니다."),
    OWNER_APPROVAL_REQUIRED(403, "직원 기안은 점주가 승인·결제한 뒤에만 본사로 전달됩니다. 예치금 결제는 점주 화면에서 진행해 주세요."),
    REQUEST_NOT_FOUND(404, "충전 요청을 찾을 수 없습니다."),
    CARD_CHARGE_NOT_FOUND(404, "카드 충전 주문을 찾을 수 없습니다."),
    CARD_PAYMENT_AMOUNT_MISMATCH(400, "결제 금액이 주문 금액과 다릅니다. 충전 창에서 다시 시작해 주세요."),
    CARD_PAYMENT_FAILED(400, "카드 결제를 완료하지 못했습니다. 카드에서 돈은 빠져나가지 않았습니다."),
    CARD_CHARGE_REFLECT_FAILED(500, "결제는 승인됐지만 예치금에 더하지 못해 결제를 취소했습니다. 잠시 후 다시 충전해 주세요."),
    PAYMENT_GATEWAY_ERROR(502, "결제 서비스에서 결과를 받지 못했습니다. 잠시 후 [결제 다시 확인]을 눌러 주세요."),
    PAYMENT_NOT_CONFIGURED(503, "카드 결제가 설정되지 않아 사용할 수 없습니다. 본사에 문의해 주세요."),
    CARD_CANCEL_NOT_FOUND(404, "카드 충전 취소 요청을 찾을 수 없습니다."),
    CARD_CANCEL_AMOUNT_INVALID(400, "취소할 수 있는 금액을 넘었습니다. 남은 결제 금액 안에서 다시 입력해 주세요."),
    CARD_CANCEL_ALREADY_REQUESTED(409, "이 결제에는 처리 중인 취소 요청이 있습니다. 결과가 나온 뒤 다시 요청해 주세요."),
    CARD_CANCEL_REASON_REQUIRED(400, "취소 사유를 입력해야 합니다."),
    CARD_CANCEL_IN_PROGRESS(409, "결제사에 보낸 카드 취소의 결과를 기다리고 있습니다. 1분쯤 뒤에 상세 화면을 새로고침해 확인해 주세요."),
    DEPOSIT_CHARGE_ALREADY_LINKED(409, "이 충전 요청은 이미 다른 충전과 연결돼 있습니다. 그 충전이 끝나거나 반려된 뒤에 다시 해 주세요."),
    CARD_CANCEL_FAILED(400, "결제사가 카드 결제 취소를 거절했습니다. 줄였던 예치금은 되돌렸습니다."),

    // 배송
    DELIVERY_NOT_FOUND(404, "배송 정보를 찾을 수 없습니다."),
    INVALID_DELIVERY_STATUS(409, "현재 상태에서는 처리할 수 없는 배송입니다."),
    ALREADY_RECEIVED(409, "이미 수령 확인된 배송입니다."),
    HQ_PURCHASE_INVALID(400, "입고 요청 내용을 확인해 주세요."),
    INVALID_SALES_PERIOD(400, "기간을 다시 골라 주세요. 시작일이 종료일보다 늦을 수 없고, 한 번에 1년까지 볼 수 있습니다."),
    INVALID_RECEIVED_QUANTITY(400, "수령 수량은 0개 이상, 발주 수량 이하로 입력해 주세요."),
    RESEND_IN_PROGRESS(409, "이미 부족분을 보충 발송 중입니다. 매장이 받은 뒤 다시 보내 주세요."),
    INVALID_RESEND_QUANTITY(400, "보충 수량은 0개 이상, 남은 부족 수량 이하로 입력해 주세요."),
    INVALID_EXPECTED_DATE(400, "도착 예정일은 오늘(발송일)부터 30일 안의 날짜로 정해 주세요."),
    INVALID_PUSH_SUBSCRIPTION(400, "이 브라우저의 알림 정보를 등록할 수 없습니다. 다른 브라우저에서 시도해 주세요."),
    INVALID_TRACKING_NUMBER(400, "운송장 번호는 필수입니다."),
    ORDER_SHIPPING_SNAPSHOT_MISSING(400, "발주에 저장된 배송 정보가 없습니다."),
    WAYBILL_INTERRUPTED(500, "운송장 발급이 중단되었습니다."),

    // 문의
    COMMENT_NOT_FOUND(404, "댓글을 찾을 수 없습니다."),
    INVALID_COMMENT_DEPTH(400, "답댓글에는 답댓글을 달 수 없습니다."),

    // 연차
    INVALID_LEAVE_PERIOD(400, "시작일은 종료일보다 늦을 수 없습니다."),
    INVALID_LEAVE_STATUS(400, "허용되지 않은 처리 상태입니다."),
    LEAVE_NOT_FOUND(404, "연차 신청 정보를 찾을 수 없습니다."),
    LEAVE_PERIOD_OVERLAP(409, "이미 신청된 연차 기간과 겹칩니다."),
    LEAVE_DRAFT_NOT_FOUND(404, "임시저장한 신청서가 없습니다. 이미 신청했거나 삭제한 신청서입니다."),
    LEAVE_DRAFT_LIMIT(409, "임시저장은 20건까지 할 수 있습니다. 쓰지 않는 신청서를 지워 주세요."),
    PROCESSOR_NOT_FOUND(404, "처리자 정보를 찾을 수 없습니다."),
    REJECT_REASON_REQUIRED(400, "반려 사유를 입력해야 합니다."),
    HOLD_REASON_REQUIRED(400, "보류 사유를 입력해야 합니다."),
    INVALID_SIGNUP_STATUS(400, "가입 승인 때 재직 상태는 재직 또는 휴직만 고를 수 있습니다."),
    INVALID_SIGNUP_ROLE(400, "가입 승인 때 역할은 직원 또는 가맹점주만 고를 수 있습니다."),
    HIRE_DATE_REQUIRED(400, "입사일을 입력해 주세요. 아직 입사 전이면 입사 예정일을 적어 주세요."),
    EMAIL_CODE_TOO_SOON(429, "인증번호를 방금 보냈습니다. 잠시 후 다시 요청해 주세요."),
    EMAIL_CODE_LIMIT(429, "인증번호를 너무 많이 요청했습니다. 1시간 뒤에 다시 시도해 주세요."),
    EMAIL_CODE_INVALID(400, "인증번호가 맞지 않습니다."),
    EMAIL_CODE_EXPIRED(400, "인증번호를 더 쓸 수 없습니다. 인증번호를 다시 받아 주세요."),
    EMAIL_NOT_VERIFIED(400, "이메일 인증이 끝났거나 시간이 지났습니다. 이메일을 다시 인증해 주세요."),
    ADJUST_REASON_REQUIRED(400, "신청 금액과 다르게 승인하려면 조정 사유를 입력해야 합니다."),

    // 근로계약서
    CONTRACT_AGREE_REQUIRED(400, "계약 내용 확인과 본사 열람에 동의해야 서명할 수 있습니다."),
    CONTRACT_ALREADY_SIGNED(409, "이미 서명한 근로계약서입니다."),
    CONTRACT_IN_PROGRESS(409, "아직 끝나지 않은 근로계약서가 있습니다. 먼저 마무리하거나 취소해 주세요."),
    CONTRACT_NOT_CHANGED(400, "바뀐 내용이 없습니다."),
    CONTRACT_NOT_FOUND(404, "근로계약서를 찾을 수 없습니다."),
    CONTRACT_REASON_REQUIRED(400, "사유를 입력해 주세요."),
    CONTRACT_REVISION_CHANGED(409, "그사이 계약 내용이 바뀌었습니다. 바뀐 내용을 다시 확인해 주세요."),
    INVALID_CONTRACT_STATUS(409, "현재 상태에서는 처리할 수 없는 근로계약서입니다."),
    INVALID_CONTRACT_TERMS(400, "근로계약서에 고쳐야 할 내용이 있습니다."),
    INVALID_SIGNATURE(400, "서명을 다시 그려 주세요."),

    // 수정 요청
    CHANGE_REQUEST_NOT_FOUND(404, "수정 요청을 찾을 수 없습니다."),
    INVALID_REQUEST_STATUS(409, "바꿀 수 없는 요청 상태입니다."),
    INVALID_REQUEST_TARGET(400, "요청 대상을 찾을 수 없습니다. 다시 선택해 주세요."),
    INVALID_ISSUE_QUANTITY(400, "배송 이상 품목과 수량을 다시 확인해 주세요."),

    // 파일
    FILE_DOWNLOAD_ERROR(500, "첨부파일 다운로드 중 오류가 발생했습니다."),
    FILE_NOT_FOUND(404, "첨부파일을 찾을 수 없습니다."),
    FILE_TOO_LARGE(400, "파일은 10MB 이하로 올려 주세요."),
    FILE_UPLOAD_ERROR(500, "파일 업로드 중 오류가 발생했습니다."),
    INVALID_FILE_EXTENSION(400, "허용되지 않는 파일 형식입니다."),
    INVALID_FILE_NAME(400, "파일 이름이 유효하지 않습니다."),
    INVALID_FILE_PATH(400, "잘못된 파일 경로입니다."),

    // AI 연동
    AI_AGENT_DISABLED(503, "AI 어시스턴트를 지금은 사용할 수 없습니다."),
    AI_AGENT_RATE_LIMITED(429, "질문을 너무 많이 보냈습니다. 잠시 후 다시 시도해 주세요."),
    AI_AGENT_TIMEOUT(504, "답변이 오래 걸려 멈췄습니다. 잠시 후 다시 시도해 주세요."),
    AI_CONVERSATION_NOT_FOUND(404, "대화를 찾을 수 없습니다. 새 대화로 시작해 주세요."),
    AI_API_ERROR(503, "AI 서비스에 연결할 수 없습니다. 잠시 후 다시 시도해 주세요."),
    AI_DESERIALIZE_ERROR(500, "AI 추천 데이터 파싱에 실패했습니다."),
    AI_DRAFT_ALREADY_EXISTS(409, "이미 AI 초안이 생성된 문의입니다."),
    AI_EXECUTION_ERROR(500, "AI 분석 처리 중 내부 오류가 발생했습니다."),
    AI_INTERRUPTED(500, "AI 분석 요청이 중단되었습니다."),
    AI_INVALID_RESPONSE(500, "AI 응답 형식이 올바르지 않습니다. 잠시 후 다시 시도해 주세요."),
    AI_NOT_CONFIGURED(503, "AI 서비스가 설정되지 않아 사용할 수 없습니다. 관리자에게 문의해 주세요."),
    AI_PARSE_ERROR(500, "AI 응답을 처리하지 못했습니다. 잠시 후 다시 시도해 주세요."),
    AI_SERVICE_ERROR(500, "AI 분석 중 오류가 발생했습니다."),
    AI_TIMEOUT(504, "AI 분석 요청이 시간 초과되었습니다. 잠시 후 다시 시도해 주세요."),
    INQUIRY_NOT_FOUND(404, "문의글을 찾을 수 없습니다."),
    NOTIFICATION_NOT_FOUND(404, "알림을 찾을 수 없습니다."),
    SYSTEM_ADMIN_MISSING(500, "시스템 관리자 계정이 없어 자동 발주를 처리할 수 없습니다. 관리자에게 문의해 주세요.");

    private final int status;
    private final String message;
}
