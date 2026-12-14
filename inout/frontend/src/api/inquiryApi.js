import client, { unwrap } from './apiClient';

// ── 공통 ───────────────────────────────────────────────────────────────────────
export function getInquiryDetail(inquiryId) {
  return unwrap(client.get(`/inquiry/${inquiryId}`, { errorContext: '문의 상세를 불러오지 못했습니다.' }));
}

export function createInquiry(formData) {
  return unwrap(
    client.post('/inquiry', formData, {
      headers: { 'Content-Type': 'multipart/form-data' },
    })
  );
}

export function deleteInquiry(inquiryId) {
  return unwrap(client.delete(`/inquiry/${inquiryId}`));
}

export function downloadInquiryFile(inquiryId) {
  return client.get(`/inquiry/${inquiryId}/download`, { errorContext: '첨부파일을 내려받지 못했습니다.', responseType: 'blob' });
}

export function createComment(inquiryId, data) {
  return unwrap(client.post(`/inquiry/${inquiryId}/comments`, data));
}

export function updateComment(inquiryId, commentId, content) {
  return unwrap(client.put(`/inquiry/${inquiryId}/comments/${commentId}`, { content }));
}

export function deleteComment(inquiryId, commentId) {
  return unwrap(client.delete(`/inquiry/${inquiryId}/comments/${commentId}`));
}

// 아래 목록의 params: { page, size, keyword } — keyword는 문의 번호·제목·작성자·매장 이름
// ── EMP 탭별 ───────────────────────────────────────────────────────────────────
export function getEmpInquiriesToAdmin(params) {
  return unwrap(client.get('/emp/inquiries/to-admin', { errorContext: '문의 목록을 불러오지 못했습니다.', params }));
}

export function getEmpInquiriesToOwner(params) {
  return unwrap(client.get('/emp/inquiries/to-owner', { errorContext: '문의 목록을 불러오지 못했습니다.', params }));
}

// ── OWNER 탭별 ─────────────────────────────────────────────────────────────────
export function getOwnerInquiriesFromStaff(params) {
  return unwrap(client.get('/owner/inquiries/from-staff', { errorContext: '문의 목록을 불러오지 못했습니다.', params }));
}

export function getOwnerInquiriesToAdmin(params) {
  return unwrap(client.get('/owner/inquiries/to-admin', { errorContext: '문의 목록을 불러오지 못했습니다.', params }));
}

/** 매장 직원이 점주에게 보낸 문의의 AI 답변 초안 만들기 */
export function createOwnerAiDraft(inquiryId) {
  return unwrap(client.post(`/owner/inquiries/${inquiryId}/ai-draft`, null, { timeout: 70000 }));   // 서버가 AI를 최대 65초 기다린다
}

// ── ADMIN 탭별 ─────────────────────────────────────────────────────────────────
/** 본사가 아직 답변하지 않은 문의. 대시보드의 '답변 대기 문의' 건수와 같은 기준 */
export function getAdminWaitingInquiries(params) {
  return unwrap(client.get('/admin/inquiries/waiting', { errorContext: '문의 목록을 불러오지 못했습니다.', params }));
}

export function getAdminInquiriesFromOwners(params) {
  return unwrap(client.get('/admin/inquiries/from-owners', { errorContext: '문의 목록을 불러오지 못했습니다.', params }));
}

export function getAdminInquiriesFromEmployees(params) {
  return unwrap(client.get('/admin/inquiries/from-employees', { errorContext: '문의 목록을 불러오지 못했습니다.', params }));
}
