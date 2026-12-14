import client, { unwrap } from './apiClient';

/** 근로계약서 API. role: 'emp' | 'owner' | 'admin' — 같은 화면이 역할마다 다른 주소를 쓴다 (무엇을 할 수 있는지는 서버가 정한다) */

export function getContracts(role, { status, storeId, workerId, keyword, page = 0, size = 10 } = {}) {
  return unwrap(client.get(`/${role}/contracts`, {
    errorContext: '근로계약서 목록을 불러오지 못했습니다.',
    params: { status: status?.length ? status.join(',') : undefined, storeId: storeId || undefined, workerId: workerId || undefined, keyword: keyword || undefined, page, size },
  }));
}

export function getContract(role, id) {
  return unwrap(client.get(`/${role}/contracts/${id}`, { errorContext: '근로계약서를 불러오지 못했습니다.' }));
}

/** 직원이 새로 쓰기 시작한다 */
export function createContract() {
  return unwrap(client.post('/emp/contracts'));
}

/** 체결된 계약서를 고치면 변경 계약이 새로 생겨 돌려받는 id가 달라진다. reason: 쓰는 중이 아니면 필수 */
export function editContract(role, id, body) {
  return unwrap(client.put(`/${role}/contracts/${id}`, body));
}

export function signContract(role, id, body) {
  return unwrap(client.post(`/${role}/contracts/${id}/sign`, body));
}

export function cancelContract(role, id, reason) {
  return unwrap(client.post(`/${role}/contracts/${id}/cancel`, { reason }));
}

/** 점주: 계약서를 쓰지 않은 우리 매장 직원 */
export function getWorkersWithoutContract() {
  return unwrap(client.get('/owner/contracts/missing', { errorContext: '계약서를 쓰지 않은 직원을 불러오지 못했습니다.' }));
}

export function requestContractWriting(workerId) {
  return unwrap(client.post(`/owner/contracts/missing/${workerId}/request`));
}
