/**
 * 백엔드 ErrorCode(resultCode) 중 화면이 직접 대응해야 하는 것들.
 * 문구 대신 코드로 분기하므로 백엔드 문구가 바뀌어도 동작이 유지된다.
 */

/** 다른 사용자가 먼저 처리했거나 재고가 바뀌어 화면 데이터가 낡았음을 뜻한다 → 화면을 다시 불러온다 */
const STALE_DATA_CODES = new Set([
  'CONCURRENCY_ERROR',
  'ALREADY_PROCESSED',
  'ALREADY_PROCESSED_DETAIL',
  'INVALID_ORDER_STATUS',
  'ORDER_CHANGED',
  'STOCK_SHORTAGE',
  'STOCK_COUNT_INVALID_STATUS',
  'STOCK_COUNT_NEGATIVE_RESULT',
  'CONTRACT_REVISION_CHANGED',
  'CONTRACT_ALREADY_SIGNED',
  'CONTRACT_IN_PROGRESS',
  'INVALID_CONTRACT_STATUS',
]);

export function isStaleDataError(err) {
  return STALE_DATA_CODES.has(err?.resultCode);
}

/** 같은 매장 사람이 이미 보낸 발주와 겹쳐 접수하지 않음 → 겹치는 발주를 보여 주고 직원이 정하게 한다 */
export function isOrderOverlap(err) {
  return err?.resultCode === 'DUPLICATE_ORDER_DRAFT';
}

/** 비밀번호 재설정 링크를 더 이상 쓸 수 없음 → 재설정 메일을 다시 받아야 한다 */
export function isUnusableResetLink(err) {
  return err?.resultCode === 'EXPIRED_LINK' || err?.resultCode === 'INVALID_LINK';
}
