import client, { unwrap } from './apiClient';

export function submitLeave(data) {
  return unwrap(client.post('/emp/vacation', data));
}

export function getMyLeaveList(params) {
  return unwrap(client.get('/emp/vacation', { errorContext: '연차 신청 목록을 불러오지 못했습니다.', params }));
}

export function getMyLeaveDetail(leaveId) {
  return unwrap(client.get(`/emp/vacation/${leaveId}`, { errorContext: '연차 신청 상세를 불러오지 못했습니다.' }));
}

export function getRemainingLeaveDays() {
  return unwrap(client.get('/emp/vacation/remaining', { errorContext: '잔여 연차를 불러오지 못했습니다.' }));
}

/** 신청하지 않고 저장해 둔 신청서 (본인만 본다) */
export function getLeaveDrafts() {
  return unwrap(client.get('/emp/vacation/drafts', { errorContext: '임시저장한 신청서를 불러오지 못했습니다.' }));
}

export function getLeaveDraft(draftId) {
  return unwrap(client.get(`/emp/vacation/drafts/${draftId}`, { errorContext: '임시저장한 신청서를 불러오지 못했습니다.' }));
}

/** draftId가 있으면 그 신청서를 고쳐 저장하고, 없으면 새로 저장한다 */
export function saveLeaveDraft(draftId, data) {
  return unwrap(draftId ? client.put(`/emp/vacation/drafts/${draftId}`, data) : client.post('/emp/vacation/drafts', data));
}

export function deleteLeaveDraft(draftId) {
  return unwrap(client.delete(`/emp/vacation/drafts/${draftId}`));
}

/** 저장해 둔 내용 그대로 신청한다. 신청되면 임시저장은 없어진다 */
export function submitLeaveDraft(draftId) {
  return unwrap(client.post(`/emp/vacation/drafts/${draftId}/submit`));
}
