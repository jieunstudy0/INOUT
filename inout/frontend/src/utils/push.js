import { getPushKey, registerPushDevice, removePushDevice } from '../api/pushApi';

/**
 * 이 기기(브라우저)에서 휴대폰 알림 받기.
 * 켜고 끈 상태는 브라우저가 가진 등록 정보(subscription)로 판단하고, 서버에는 "이 기기의 주인"을 알려 둔다.
 */
const supported = () => 'serviceWorker' in navigator && 'PushManager' in window && 'Notification' in window;
const isIos = () => /iphone|ipad|ipod/i.test(navigator.userAgent);

async function currentSubscription() {
  if (!supported()) return null;
  const registration = await navigator.serviceWorker.getRegistration();
  return (await registration?.pushManager.getSubscription()) || null;
}

/**
 * 'on' | 'off' | 'denied'(브라우저에서 막음) | 'install'(아이폰은 홈 화면에 추가해야 됨) | 'unavailable'(이 브라우저·서버에서는 못 씀)
 */
export async function pushState() {
  if (!await getPushKey()) return 'unavailable';
  if (!supported()) return isIos() ? 'install' : 'unavailable';
  if (Notification.permission === 'denied') return 'denied';
  if (!await navigator.serviceWorker.getRegistration()) return 'unavailable';
  return await currentSubscription() ? 'on' : 'off';
}

/** 켠다. 권한을 묻는 창은 버튼을 눌렀을 때만 띄울 수 있어 맨 먼저 부른다. 끝난 뒤의 상태를 돌려준다 */
export async function enablePush() {
  const permission = await Notification.requestPermission();
  if (permission !== 'granted') return permission === 'denied' ? 'denied' : 'off';
  await subscribe();
  return 'on';
}

async function subscribe(options) {
  const registration = await navigator.serviceWorker.getRegistration();
  const subscription = await registration.pushManager.subscribe({
    userVisibleOnly: true,
    applicationServerKey: toBytes(await getPushKey()),
  });
  try {
    await registerPushDevice(subscription, options);
  } catch (err) {
    await subscription.unsubscribe();   // 서버가 모르는 기기를 '켜짐'으로 보이지 않게
    throw err;
  }
}

export async function disablePush() {
  const subscription = await currentSubscription();
  if (!subscription) return;
  await removePushDevice(subscription.endpoint);
  await subscription.unsubscribe();
}

/**
 * 로그인한 화면이 열릴 때: 알림을 켜 둔 기기면 지금 로그인한 사람의 기기로 등록한다.
 * 서버의 열쇠가 바뀌었으면 예전 등록으로는 받을 수 없으므로 새로 등록한다.
 */
export async function syncPush() {
  try {
    const subscription = await currentSubscription();
    if (!subscription) return;
    const key = await getPushKey();
    if (!key) return;
    if (sameKey(subscription.options.applicationServerKey, toBytes(key))) {
      await registerPushDevice(subscription, { silent: true });
    } else {
      await subscription.unsubscribe();
      await subscribe({ silent: true });
    }
  } catch {
    /* 알림만 안 온다. 다음에 화면을 열 때 다시 시도한다 */
  }
}

/** 로그아웃: 서버에서만 지운다. 기기의 '켜짐'은 남아, 다시 로그인하면 이어서 받는다 */
export async function detachPush() {
  try {
    const subscription = await currentSubscription();
    if (subscription) await removePushDevice(subscription.endpoint, { silent: true });
  } catch {
    /* 로그아웃은 그대로 진행한다 */
  }
}

function toBytes(base64url) {
  const base64 = base64url.replace(/-/g, '+').replace(/_/g, '/');
  return Uint8Array.from(atob(base64), (c) => c.charCodeAt(0));
}

function sameKey(buffer, bytes) {
  if (!buffer) return true;   // 알려 주지 않는 브라우저에서는 그대로 쓴다
  const mine = new Uint8Array(buffer);
  return mine.length === bytes.length && mine.every((b, i) => b === bytes[i]);
}
