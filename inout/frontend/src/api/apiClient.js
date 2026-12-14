import axios from 'axios';
import { Toast } from '../utils/toast';
import { navigateTo } from '../utils/navigation';
import { clearSession, renewAccessToken } from '../utils/session';

const sharedConfig = {
  baseURL: '/api',
  timeout: 15000,
  withCredentials: true,
  headers: { 'Content-Type': 'application/json' },
};

async function parseApiError(error) {
  const status = error?.response?.status ?? null;
  let data = error?.response?.data;
  // responseType: 'blob'(파일 다운로드) 요청은 오류 본문도 Blob으로 오므로 JSON으로 풀어 header.message를 읽는다
  if (data instanceof Blob && data.type?.includes('application/json')) {
    try {
      data = JSON.parse(await data.text());
    } catch {
      data = null;
    }
  }
  const message =
    data?.header?.message
    || data?.message
    || (error?.response
      ? '요청을 처리하지 못했습니다. 잠시 후 다시 시도해 주세요.'
      : '서버에 연결할 수 없습니다. 네트워크 상태를 확인해 주세요.');
  // 검증 오류(@Valid 실패)일 때만 body가 [{ field, message }] 배열로 온다
  const errors = Array.isArray(data?.body) ? data.body : [];
  const resultCode = data?.header?.resultCode || null;
  return { status, message, errors, resultCode };
}

/** 서버 검증 오류 목록을 { 필드이름: 문구 } 형태로 바꾼다 (입력칸별 오류 표시용) */
export function toFieldErrors(errors = []) {
  return Object.fromEntries(errors.map((e) => [e.field, e.message]));
}

/**
 * 어느 화면에서 나든 대응이 같은 resultCode는 토스트에 다음 행동 버튼을 붙인다.
 * (화면마다 다르게 대응하는 코드는 utils/resultCodes.js를 쓴다)
 */
const RESULT_CODE_ACTIONS = {
  INSUFFICIENT_BALANCE: { label: '예치금 충전하러 가기', onClick: () => navigateTo('/owner/deposit') },
};

/**
 * 인증 필요 API — Authorization 주입. 401이면 로그인을 이어 받아 같은 요청을 한 번 다시 보내고, 안 되면 로그인 화면으로 간다.
 * 실패 토스트는 이 인터셉터가 한 번만 띄운다. 화면의 catch에서는 토스트를 다시 띄우지 않고
 * 화면 상태 정리(목록 비우기, 모달 닫기, 입력칸 오류 표시)만 한다.
 */
const client = axios.create(sharedConfig);

client.interceptors.request.use(
  (config) => {
    const token = localStorage.getItem('accessToken');
    if (token) {
      config.headers.Authorization = `Bearer ${token}`;
    }
    return config;
  },
  (error) => Promise.reject(error),
);

client.interceptors.response.use(
  (response) => response,
  async (error) => {
    const { status, message, errors, resultCode } = await parseApiError(error);

    if (status === 401 && window.location.pathname !== '/login') {
      const config = error.config;
      // AUTH_401은 서버가 요청을 처리하기 전에 막은 것이라, 저장 요청도 다시 보내면 한 번만 처리된다
      if (resultCode === 'AUTH_401' && !config.retriedAfterRenew) {
        let token;
        try {
          token = await renewAccessToken(String(config.headers?.Authorization || '').replace('Bearer ', ''));
        } catch {
          const offline = '서버에 연결할 수 없습니다. 잠시 후 다시 시도해 주세요.';
          if (!config.silent) Toast.error(offline);
          return Promise.reject({ status: null, message: offline, errors: [], resultCode: null });
        }
        if (token) return client({ ...config, retriedAfterRenew: true });
      }
      clearSession();
      Toast.warning('세션이 만료되었습니다. 다시 로그인해 주세요.');
      window.location.href = '/login';
    } else if (status === 403) {
      Toast.error('접근 권한이 없습니다.');
    } else if (error?.config?.silent) {
      // 주기적으로 다시 부르는 요청(알림 배지 등)은 실패해도 오류 창을 띄우지 않는다.
    } else if (error?.config?.handledCodes?.includes(resultCode)) {
      // 부른 화면이 이 실패를 안내 창으로 직접 보여 준다 (같은 내용을 두 번 띄우지 않게).
    } else {
      // 5xx·네트워크 오류는 서버 문구가 일반적이므로, 요청에 붙인 화면 문맥(errorContext)을 앞에 덧붙인다.
      // 4xx는 서버 문구가 이미 구체적이라 그대로 쓰고, 검증 오류면 첫 번째 필드 오류를 보여 준다.
      const context = error?.config?.errorContext;
      const withContext = context && (status == null || status >= 500) ? `${context} ${message}` : message;
      Toast.error(errors[0]?.message || withContext, undefined, RESULT_CODE_ACTIONS[resultCode]);
    }
    return Promise.reject({ status, message, errors, resultCode });
  },
);

/**
 * 비인증(공개) API — login / find / password reset 등.
 * withCredentials 로 HttpOnly Refresh Token 쿠키를 크로스 도메인에서도 주고·전송한다.
 * Authorization 주입·401 리다이렉트는 하지 않는다.
 */
export const publicClient = axios.create(sharedConfig);

publicClient.interceptors.response.use(
  (response) => response,
  async (error) => {
    const { status, message, errors, resultCode } = await parseApiError(error);
    return Promise.reject({ status, message, errors, resultCode });
  },
);

export function unwrap(responsePromise) {
  return responsePromise.then((response) => {
    const payload = response?.data;
    if (!payload) throw new Error('응답 데이터가 비어 있습니다.');

    if (Object.prototype.hasOwnProperty.call(payload, 'body')) {
      const body = payload.body;
      return body == null ? [] : body;
    }
    if (Object.prototype.hasOwnProperty.call(payload, 'data')) {
      return payload.data != null ? payload.data : [];
    }
    return payload;
  });
}

export default client;
