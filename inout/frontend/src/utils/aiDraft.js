import { Toast } from './toast';

/** AI는 모르거나 사람이 정할 내용을 '[확인 후 입력: 무엇]'으로 비워 둔다 (서버 AiCsService.BLANK_EXAMPLE). 남아 있으면 알리고 true */
export function warnIfDraftBlank(content) {
  if (!content.includes('[확인 후 입력')) return false;
  Toast.warning('초안에서 [확인 후 입력]으로 남은 곳을 채운 뒤 등록해 주세요.');
  return true;
}
