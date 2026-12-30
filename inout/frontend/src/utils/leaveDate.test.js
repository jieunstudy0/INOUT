import { afterEach, beforeEach, expect, test, vi } from 'vitest';
import { earliestStart, fitHalfDay, leaveDateError } from './leaveDate.js';

beforeEach(() => { vi.useFakeTimers(); vi.setSystemTime(new Date(2026, 11, 30, 23, 50)); });
afterEach(() => vi.useRealTimers());

test('지난 날짜는 병가만 신청할 수 있다', () => {
  expect(leaveDateError({ startDate: '2026-12-29', type: 'ANNUAL' })).toContain('병가만');
  expect(leaveDateError({ startDate: '2026-12-29', type: 'HALF_DAY' })).toContain('병가만');
  expect(leaveDateError({ startDate: '2026-12-29', type: 'SICK' })).toBeNull();
  expect(leaveDateError({ startDate: '2026-12-30', type: 'ANNUAL' })).toBeNull();
  expect(earliestStart('ANNUAL')).toBe('2026-12-30');
  expect(earliestStart('SICK')).toBeUndefined();
});

test('반차는 종료일을 시작일에 맞춘다', () => {
  expect(fitHalfDay({ type: 'HALF_DAY', startDate: '2027-01-04', endDate: '2027-01-06' }).endDate).toBe('2027-01-04');
  expect(fitHalfDay({ type: 'ANNUAL', startDate: '2027-01-04', endDate: '2027-01-06' }).endDate).toBe('2027-01-06');
});
