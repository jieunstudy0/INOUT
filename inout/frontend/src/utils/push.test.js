import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { getPushKey, registerPushDevice, removePushDevice } from '../api/pushApi';
import { detachPush, disablePush, enablePush, pushState, syncPush } from './push';

vi.mock('../api/pushApi', () => ({ getPushKey: vi.fn(), registerPushDevice: vi.fn(), removePushDevice: vi.fn() }));

const KEY = 'AQID';   // 1, 2, 3
let current;
let pushManager;

function subscription(key = [1, 2, 3]) {
  return {
    endpoint: 'https://fcm.googleapis.com/fcm/send/device',
    options: { applicationServerKey: new Uint8Array(key).buffer },
    unsubscribe: vi.fn(async () => { current = null; }),
  };
}

beforeEach(() => {
  vi.clearAllMocks();
  current = null;
  getPushKey.mockResolvedValue(KEY);
  registerPushDevice.mockResolvedValue(null);
  removePushDevice.mockResolvedValue(null);
  pushManager = {
    getSubscription: async () => current,
    subscribe: vi.fn(async () => { current = subscription(); return current; }),
  };
  vi.stubGlobal('PushManager', class {});
  vi.stubGlobal('Notification', { permission: 'default', requestPermission: vi.fn(async () => 'granted') });
  Object.defineProperty(navigator, 'serviceWorker', { configurable: true, value: { getRegistration: async () => ({ pushManager }) } });
});
afterEach(() => { vi.unstubAllGlobals(); delete navigator.serviceWorker; });

describe('휴대폰 알림', () => {
  it('켜면 서버에 이 기기를 등록하고, 끄면 서버와 브라우저에서 모두 지운다', async () => {
    expect(await pushState()).toBe('off');
    expect(await enablePush()).toBe('on');
    expect(registerPushDevice).toHaveBeenCalledTimes(1);
    expect(await pushState()).toBe('on');

    await disablePush();
    expect(removePushDevice).toHaveBeenCalledWith('https://fcm.googleapis.com/fcm/send/device');
    expect(await pushState()).toBe('off');
  });

  it('권한을 거절하면 등록하지 않는다', async () => {
    Notification.requestPermission.mockResolvedValue('denied');
    expect(await enablePush()).toBe('denied');
    expect(pushManager.subscribe).not.toHaveBeenCalled();
  });

  it('서버 등록이 실패하면 켜진 것으로 보이지 않게 브라우저 등록도 되돌린다', async () => {
    registerPushDevice.mockRejectedValue(new Error('500'));
    await expect(enablePush()).rejects.toThrow();
    expect(await pushState()).toBe('off');
  });

  it('서버에 열쇠가 없으면 쓸 수 없는 상태다', async () => {
    getPushKey.mockResolvedValue(null);
    expect(await pushState()).toBe('unavailable');
  });

  it('로그아웃하면 서버에서만 지우고, 다시 화면을 열면 지금 로그인한 사람의 기기로 등록한다', async () => {
    current = subscription();
    await detachPush();
    expect(removePushDevice).toHaveBeenCalledTimes(1);
    expect(current).not.toBeNull();

    await syncPush();
    expect(registerPushDevice).toHaveBeenCalledTimes(1);
    expect(pushManager.subscribe).not.toHaveBeenCalled();
  });

  it('서버의 열쇠가 바뀌었으면 새로 등록한다', async () => {
    const old = subscription([9, 9, 9]);
    current = old;
    await syncPush();
    expect(old.unsubscribe).toHaveBeenCalled();
    expect(pushManager.subscribe).toHaveBeenCalledTimes(1);
  });

  it('알림을 켠 적 없는 기기는 화면을 열어도 서버를 부르지 않는다', async () => {
    await syncPush();
    expect(getPushKey).not.toHaveBeenCalled();
  });
});
