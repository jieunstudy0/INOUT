import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { deleteInquiry, getInquiryDetail } from '../api/inquiryApi';
import { confirmDialog } from '../utils/dialog';
import InquiryDetailOwnerPage from './InquiryDetailOwnerPage';

vi.mock('../api/inquiryApi', () => ({
  getInquiryDetail: vi.fn(), deleteInquiry: vi.fn(), createOwnerAiDraft: vi.fn(),
  createComment: vi.fn(), updateComment: vi.fn(), deleteComment: vi.fn(), downloadInquiryFile: vi.fn(),
}));
vi.mock('../utils/dialog', () => ({ confirmDialog: vi.fn() }));

// 서버가 주는 토큰과 같게, 회원 번호 없이 이메일(sub)만 넣는다
const token = `h.${btoa(JSON.stringify({ sub: 'owner1@test.com', roles: ['ROLE_OWNER'] }))}.s`;

async function open(mine) {
  localStorage.setItem('accessToken', token);
  getInquiryDetail.mockResolvedValue({
    inquiryId: 7, title: '원재료 공급 일정', content: '언제부터 되나요?', authorName: '박지훈', authorId: 2227, mine,
    targetType: 'ADMIN', createdAt: '2026-12-29T10:00:00', comments: [],
  });
  render(
    <MemoryRouter initialEntries={['/owner/inquiries/7']}>
      <Routes>
        <Route path="/owner/inquiries/:inquiryId" element={<InquiryDetailOwnerPage />} />
        <Route path="/owner/inquiries" element={<p>문의 목록</p>} />
      </Routes>
    </MemoryRouter>,
  );
  await screen.findByText('원재료 공급 일정');
}

afterEach(() => { cleanup(); localStorage.clear(); });

describe('점주 문의 상세의 글 삭제', () => {
  it('내가 쓴 글이면 지우고 목록으로 돌아간다', async () => {
    confirmDialog.mockResolvedValue(true);
    deleteInquiry.mockResolvedValue(null);
    await open(true);

    fireEvent.click(screen.getByRole('button', { name: '글 삭제' }));

    await screen.findByText('문의 목록');
    await waitFor(() => expect(deleteInquiry).toHaveBeenCalledWith('7'));
  });

  it('직원이 쓴 글에는 삭제 버튼이 없다', async () => {
    await open(false);
    expect(screen.queryByRole('button', { name: '글 삭제' })).toBeNull();
  });
});
