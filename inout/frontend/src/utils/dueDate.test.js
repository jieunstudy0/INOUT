import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { daysLeft, dueRange, isDueDateValid } from './dueDate';

beforeEach(() => { vi.useFakeTimers(); vi.setSystemTime(new Date(2026, 11, 28, 23, 30)); });
afterEach(() => vi.useRealTimers());

it('배송 요청 기한은 내일부터 90일 안에서만 고를 수 있다', () => {
  expect(dueRange()).toEqual({ min: '2026-12-29', max: '2027-03-28' });
  expect(isDueDateValid('2026-12-28')).toBe(false);
  expect(isDueDateValid('2026-12-29')).toBe(true);
  expect(isDueDateValid('2027-03-28')).toBe(true);
  expect(isDueDateValid('2027-03-29')).toBe(false);
});

it('기한은 정하지 않아도 된다', () => expect(isDueDateValid('')).toBe(true));

it('밤늦게 봐도 남은 날은 날짜로 센다', () => {
  expect(daysLeft('2026-12-29')).toBe(1);
  expect(daysLeft('2026-12-27')).toBe(-1);
});
