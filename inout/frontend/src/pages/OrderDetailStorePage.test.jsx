import { cleanup, render, screen } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { getOwnerDeliveryDetail } from '../api/deliveryOwnerApi';
import { getEmpOrderDetail } from '../api/orderEmpApi';
import { getOwnerOrderDetail } from '../api/orderOwnerApi';
import OrderDetailStorePage from './OrderDetailStorePage';

vi.mock('../api/orderOwnerApi', () => ({ getOwnerOrderDetail: vi.fn(), modifyAndApproveOwnerOrder: vi.fn(), rejectOwnerDraft: vi.fn() }));
vi.mock('../api/orderEmpApi', () => ({ getEmpOrderDetail: vi.fn() }));
vi.mock('../api/deliveryOwnerApi', () => ({ getOwnerDeliveryDetail: vi.fn() }));
vi.mock('../api/deliveryEmpApi', () => ({ getEmpStoreDeliveryDetail: vi.fn() }));

const order = (values, itemStatus = 'REJECTED') => ({
  orderRequestId: 7, storeName: '인아웃 합정점', employeeName: '김직원', totalPrice: 20000, requestDate: '2026-12-28T10:00:00',
  rejectReason: null, rejectedByOwner: false,
  items: [{ orderDetailId: 1, itemId: 11, itemName: '원두 1kg', quantity: 2, priceSnapshot: 10000, status: itemStatus, processReason: null }],
  ...values,
});

async function open(role, data) {
  (role === 'owner' ? getOwnerOrderDetail : getEmpOrderDetail).mockResolvedValue(data);
  getOwnerDeliveryDetail.mockResolvedValue({ status: 'READY' });
  render(
    <MemoryRouter initialEntries={[`/${role}/orders/7`]}>
      <Routes><Route path={`/${role}/orders/:orderId`} element={<OrderDetailStorePage role={role} />} /></Routes>
    </MemoryRouter>,
  );
  await screen.findByText('신청 품목 내역');
}

afterEach(cleanup);

describe('발주 상세의 반려·취소 표시', () => {
  it.each(['owner', 'emp'])('점주가 반려한 기안은 "점주 반려"로 보인다 (%s 화면)', async (role) => {
    await open(role, order({ status: 'REJECTED', rejectedByOwner: true, rejectReason: '재고 있음' }));

    expect(screen.getByText('점주 반려')).toBeTruthy();
    expect(screen.queryByText('본사 반려')).toBeNull();
    expect(screen.getByText(/예치금은 그대로입니다/)).toBeTruthy();
  });

  it('본사가 반려한 발주는 "본사 반려"와 환불 안내가 보인다', async () => {
    await open('owner', order({ status: 'REJECTED', rejectReason: '결품' }));

    expect(screen.getByText('본사 반려')).toBeTruthy();
    expect(screen.getByText(/예치금은 환불되었습니다/)).toBeTruthy();
  });

  it('취소한 발주에는 반려 문구가 없고 "취소 사유"로 보인다', async () => {
    await open('owner', order({ status: 'CANCELLED', rejectReason: '중복 발주' }));

    expect(screen.queryByText(/반려/)).toBeNull();
    expect(screen.getByText('취소 사유')).toBeTruthy();
  });
});

describe('기안을 처리하는 버튼', () => {
  const draft = order({ status: 'REQUESTED' }, 'WAITING');

  it('점주에게는 보인다', async () => {
    await open('owner', draft);
    expect(screen.getByRole('button', { name: '본사에 승인 요청' })).toBeTruthy();
    expect(screen.getByRole('button', { name: '기안 반려' })).toBeTruthy();
  });

  it('직원에게는 보이지 않는다', async () => {
    await open('emp', draft);
    expect(screen.queryByRole('button', { name: '본사에 승인 요청' })).toBeNull();
    expect(screen.queryByRole('button', { name: '기안 반려' })).toBeNull();
  });

  it('이미 결제한 발주에는 점주에게도 보이지 않는다', async () => {
    await open('owner', order({ status: 'ORDERED' }, 'WAITING'));
    expect(screen.queryByRole('button', { name: '본사에 승인 요청' })).toBeNull();
  });
});
