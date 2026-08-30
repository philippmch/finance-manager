import {
  calculateExpenseTotal,
  formatLocalDateTime,
  formatLocalDateTimeForInput,
  parseLocalDateTime,
  roundToCents,
  startOfLocalWeek,
  toLocalDateTime
} from './date-time.util';
import { TransactionType } from '../models/transaction.model';

describe('date-time utilities', () => {
  it('keeps LocalDateTime wall-clock components when parsing and formatting', () => {
    const value = '2025-01-15T14:30:45';
    const parsed = parseLocalDateTime(value);

    expect(parsed).not.toBeNull();
    expect(parsed?.getFullYear()).toBe(2025);
    expect(parsed?.getMonth()).toBe(0);
    expect(parsed?.getDate()).toBe(15);
    expect(parsed?.getHours()).toBe(14);
    expect(parsed?.getMinutes()).toBe(30);
    expect(formatLocalDateTime(parsed!)).toBe(value);
    expect(formatLocalDateTimeForInput(value)).toBe('2025-01-15T14:30:45');
  });

  it('serializes local form values without a timezone or UTC conversion', () => {
    expect(toLocalDateTime('2025-07-01T09:05')).toBe('2025-07-01T09:05:00');
    expect(toLocalDateTime('2025-07-01T09:05:12.123')).toBe('2025-07-01T09:05:12.123');
  });

  it('starts weeks on Monday, including when today is Sunday', () => {
    const sunday = new Date(2025, 0, 19, 16, 20, 0);
    const monday = startOfLocalWeek(sunday);

    expect(monday.getFullYear()).toBe(2025);
    expect(monday.getMonth()).toBe(0);
    expect(monday.getDate()).toBe(13);
    expect(monday.getDay()).toBe(1);
    expect(monday.getHours()).toBe(0);
  });

  it('rounds totals to cents after filtering expenses', () => {
    const transactions = [
      { description: 'Coffee', amount: 0.1, date: '2025-01-01T10:00:00', category: 'Food', type: TransactionType.EXPENSE },
      { description: 'Refund', amount: 1000.005, date: '2025-01-01T11:00:00', category: 'Other', type: TransactionType.INCOME },
      { description: 'Lunch', amount: 0.2, date: '2025-01-01T12:00:00', category: 'Food', type: TransactionType.EXPENSE }
    ];

    expect(roundToCents(0.1 + 0.2)).toBe(0.3);
    expect(calculateExpenseTotal(transactions)).toBe(0.3);
  });
});
