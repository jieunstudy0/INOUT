import { todayText } from './dueDate.js';

/** 연차 신청 날짜 확인. 서버 AnnualLeaveService.requireSubmittable과 같은 규칙. 날짜는 'YYYY-MM-DD' */

/** 고를 수 있는 가장 이른 시작일. 병가는 지난 날짜도 된다 */
export const earliestStart = (type) => (type === 'SICK' ? undefined : todayText());

/** 반차는 하루라서 종료일을 시작일에 맞춘다 */
export const fitHalfDay = (form) => (form.type === 'HALF_DAY' ? { ...form, endDate: form.startDate } : form);

/** 신청할 수 없는 이유 (없으면 null) */
export const leaveDateError = ({ startDate, type }) =>
  (type !== 'SICK' && startDate < todayText() ? '지난 날짜는 병가만 신청할 수 있습니다. 날짜를 다시 골라 주세요.' : null);
