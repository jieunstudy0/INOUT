import { cleanup, render, screen } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { afterEach, expect, it } from 'vitest';
import RoleGuard from './RoleGuard';

const tokenOf = (role) => `x.${btoa(JSON.stringify({ roles: role }))}.x`;

function open(path, role) {
  if (role) localStorage.setItem('accessToken', tokenOf(role));
  render(
    <MemoryRouter initialEntries={[path]}>
      <Routes>
        <Route path="/login" element="로그인 화면" />
        <Route path="/onboarding/complete-profile" element="가입 마무리 화면" />
        <Route path="/admin/dashboard" element="본사 홈" />
        <Route path="/owner/dashboard" element="점주 홈" />
        <Route path="/emp/dashboard" element="직원 홈" />
        <Route path="*" element={<RoleGuard>업무 화면</RoleGuard>} />
      </Routes>
    </MemoryRouter>,
  );
}

afterEach(() => { cleanup(); localStorage.clear(); });

it.each([
  ['로그인하지 않으면 로그인 화면으로', '/owner/orders', null, '로그인 화면'],
  ['직원이 점주 주소를 열면 직원 홈으로', '/owner/orders', 'ROLE_EMPLOYEE', '직원 홈'],
  ['점주가 본사 주소를 열면 점주 홈으로', '/admin/orders', 'ROLE_OWNER', '점주 홈'],
  ['본사가 점주 주소를 열면 본사 홈으로', '/owner/orders', 'ROLE_ADMIN', '본사 홈'],
  ['가입을 마치지 않았으면 가입 마무리 화면으로', '/emp/orders', 'ROLE_GUEST', '가입 마무리 화면'],
  ['자기 역할의 주소는 그대로 연다', '/owner/orders', 'ROLE_OWNER', '업무 화면'],
])('%s', (_, path, role, expected) => {
  open(path, role);
  expect(screen.getByText(expected)).toBeTruthy();
});
