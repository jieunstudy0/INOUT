/** 연차 종류 이름 (서버의 LeaveType) */
export const LEAVE_TYPE_LABEL = { ANNUAL: '연차', HALF_DAY: '반차', SICK: '병가' };

/** 연차 목록의 종류 고르기 칸 (ListSearch) */
export const LEAVE_TYPE_SELECT = { key: 'type', label: '연차 종류', all: '모든 종류', options: Object.entries(LEAVE_TYPE_LABEL) };
