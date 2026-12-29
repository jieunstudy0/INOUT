import { AxiosError } from 'axios';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { renewAccessToken } from '../utils/session';
import { Toast } from '../utils/toast';
import client from './apiClient';

vi.mock('../utils/session', () => ({ clearSession: vi.fn(), renewAccessToken: vi.fn() }));

/** 서버가 이 상태와 본문으로 실패했다고 답하게 한다 */
const failWith = (status, header, body = null) => (config) => Promise.reject(
  new AxiosError('실패', undefined, config, null, { status, data: { header, body }, config }),
);
const call = (adapter, options) => client.get('/test', { adapter, ...options }).catch((e) => e);

beforeEach(() => { vi.spyOn(Toast, 'error').mockImplementation(() => {}); });
afterEach(() => localStorage.clear());

describe('실패 안내', () => {
  it('403은 서버가 보낸 거절 이유를 그대로 보여 준다', async () => {
    await call(failWith(403, { message: '소속 매장의 발주만 처리할 수 있습니다.', resultCode: 'CROSS_STORE_FORBIDDEN' }), { errorContext: '발주를 불러오지 못했습니다.' });
    expect(Toast.error).toHaveBeenCalledExactlyOnceWith('소속 매장의 발주만 처리할 수 있습니다.', undefined, undefined);
  });

  it('500은 어느 화면의 실패인지 앞에 붙인다', async () => {
    await call(failWith(500, { message: '잠시 후 다시 시도해 주세요.' }), { errorContext: '발주를 불러오지 못했습니다.' });
    expect(Toast.error.mock.calls[0][0]).toBe('발주를 불러오지 못했습니다. 잠시 후 다시 시도해 주세요.');
  });

  it('입력 검증 오류는 첫 번째 칸의 문구를 보여 준다', async () => {
    const error = await call(failWith(400, { message: '입력값 오류' }, [{ field: 'phone', message: '연락처를 입력해 주세요.' }]));
    expect(Toast.error.mock.calls[0][0]).toBe('연락처를 입력해 주세요.');
    expect(error.errors).toHaveLength(1);
  });

  it('잔액이 부족하면 충전하러 가는 버튼을 붙인다', async () => {
    await call(failWith(400, { message: '잔액이 부족합니다.', resultCode: 'INSUFFICIENT_BALANCE' }));
    expect(Toast.error.mock.calls[0][2].label).toBe('예치금 충전하러 가기');
  });

  it('조용히 부른 요청은 안내를 띄우지 않는다', async () => {
    await call(failWith(500, { message: '오류' }), { silent: true });
    expect(Toast.error).not.toHaveBeenCalled();
  });
});

it('로그인이 만료되면 새 토큰을 받아 같은 요청을 한 번만 다시 보낸다', async () => {
  localStorage.setItem('accessToken', 'old');
  renewAccessToken.mockImplementation(async () => { localStorage.setItem('accessToken', 'new'); return 'new'; });
  const sent = [];
  const adapter = (config) => {
    sent.push(config.headers.Authorization);
    return sent.length === 1 ? failWith(401, { resultCode: 'AUTH_401' })(config) : Promise.resolve({ status: 200, data: 'ok', config, headers: {} });
  };

  const response = await client.get('/test', { adapter });

  expect(response.data).toBe('ok');
  expect(sent).toEqual(['Bearer old', 'Bearer new']);
});
