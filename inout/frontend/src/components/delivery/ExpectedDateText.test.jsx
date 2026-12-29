import { cleanup, render } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import ExpectedDateText from './ExpectedDateText';

describe('도착 예정일 표시', () => {
  beforeEach(() => { vi.useFakeTimers(); vi.setSystemTime(new Date(2026, 11, 29, 9)); });
  afterEach(() => { cleanup(); vi.useRealTimers(); });
  const text = (props) => render(<ExpectedDateText {...props} />).container.textContent;

  it.each([
    ['2026-12-29', '오늘'], ['2026-12-30', '내일'], ['2027-01-02', '4일 뒤'], ['2026-12-27', '2일 늦음'],
  ])('%s이면 "%s"', (date, label) => {
    expect(text({ date })).toMatch(new RegExp(`도착 예정 · ${label}$`));
  });

  it('이미 도착한 배송은 늦었다고 하지 않고 날짜만 보여 준다', () => {
    expect(text({ date: '2026-12-27', open: false })).toMatch(/도착 예정$/);
  });

  it('예정일이 없으면 아무것도 그리지 않는다', () => {
    expect(text({ date: null })).toBe('');
  });
});
