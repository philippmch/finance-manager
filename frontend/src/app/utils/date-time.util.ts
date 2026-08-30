import { Transaction, TransactionType } from '../models/transaction.model';

const LOCAL_DATE_TIME_PATTERN =
  /^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})(?::(\d{2})(?:\.(\d{1,9}))?)?$/;
const LOCAL_DATE_PATTERN = /^(\d{4})-(\d{2})-(\d{2})$/;

export type DateTimeLike = string | Date | null | undefined;

function pad(value: number, length = 2): string {
  return String(value).padStart(length, '0');
}

function localDateFromParts(
  year: number,
  month: number,
  day: number,
  hour: number,
  minute: number,
  second: number,
  millisecond: number
): Date | null {
  if (
    month < 1 || month > 12 ||
    day < 1 || day > 31 ||
    hour < 0 || hour > 23 ||
    minute < 0 || minute > 59 ||
    second < 0 || second > 59
  ) {
    return null;
  }

  const result = new Date();
  result.setFullYear(year, month - 1, day);
  result.setHours(hour, minute, second, millisecond);

  // Date normalises invalid calendar dates (for example, April 31). Reject
  // those values so they never silently become a different transaction date.
  if (
    result.getFullYear() !== year ||
    result.getMonth() !== month - 1 ||
    result.getDate() !== day ||
    result.getHours() !== hour ||
    result.getMinutes() !== minute ||
    result.getSeconds() !== second
  ) {
    return null;
  }

  return result;
}

/** Parse a backend LocalDateTime without treating it as a UTC instant. */
export function parseLocalDateTime(value: DateTimeLike): Date | null {
  if (value instanceof Date) {
    return Number.isNaN(value.getTime()) ? null : new Date(value.getTime());
  }

  if (!value) {
    return null;
  }

  const trimmed = value.trim();
  const dateMatch = LOCAL_DATE_PATTERN.exec(trimmed);
  if (dateMatch) {
    return localDateFromParts(Number(dateMatch[1]), Number(dateMatch[2]), Number(dateMatch[3]), 0, 0, 0, 0);
  }
  const match = LOCAL_DATE_TIME_PATTERN.exec(trimmed);
  if (!match) {
    // This fallback is only for legacy values that include an explicit offset
    // or timezone. LocalDateTime values from the API always use the branch
    // above and therefore never pass through UTC conversion.
    const parsed = new Date(trimmed);
    return Number.isNaN(parsed.getTime()) ? null : parsed;
  }

  const fraction = match[7] ?? '';
  const milliseconds = Number((fraction + '000').slice(0, 3));
  return localDateFromParts(
    Number(match[1]),
    Number(match[2]),
    Number(match[3]),
    Number(match[4]),
    Number(match[5]),
    Number(match[6] ?? 0),
    milliseconds
  );
}

export const localDateTimeToDate = parseLocalDateTime;

/** Parse a backend LocalDate as a calendar date in the user's local zone. */
export function parseLocalDate(value: DateTimeLike): Date | null {
  if (value instanceof Date) {
    return Number.isNaN(value.getTime()) ? null : new Date(value.getTime());
  }
  if (!value) return null;
  const trimmed = value.trim();
  const match = LOCAL_DATE_PATTERN.exec(trimmed);
  if (match) return localDateFromParts(Number(match[1]), Number(match[2]), Number(match[3]), 0, 0, 0, 0);
  return parseLocalDateTime(trimmed);
}

/** Format a Date using the user's local calendar and clock components. */
export function formatLocalDateTime(value: Date): string {
  if (Number.isNaN(value.getTime())) {
    throw new Error('Cannot format an invalid date');
  }

  return [
    `${pad(value.getFullYear(), 4)}-${pad(value.getMonth() + 1)}-${pad(value.getDate())}`,
    `${pad(value.getHours())}:${pad(value.getMinutes())}:${pad(value.getSeconds())}`
  ].join('T');
}

/** Format a LocalDateTime for an HTML datetime-local input. */
export function formatLocalDateTimeForInput(value: DateTimeLike): string {
  if (value instanceof Date) {
    return formatLocalDateTime(value);
  }

  if (!value) {
    return '';
  }

  const trimmed = value.trim();
  const match = LOCAL_DATE_TIME_PATTERN.exec(trimmed);
  if (match) {
    return `${match[1]}-${match[2]}-${match[3]}T${match[4]}:${match[5]}:${match[6] ?? '00'}${match[7] ? `.${match[7]}` : ''}`;
  }

  const parsed = parseLocalDateTime(trimmed);
  return parsed ? formatLocalDateTimeForInput(parsed) : '';
}

/**
 * Convert an input or Date into the timezone-free ISO shape expected by the
 * backend's Java LocalDateTime fields.
 */
export function toLocalDateTime(value: string | Date): string {
  if (value instanceof Date) {
    return formatLocalDateTime(value);
  }

  const trimmed = value.trim();
  const match = LOCAL_DATE_TIME_PATTERN.exec(trimmed);
  if (!match) {
    throw new Error('Expected a local date and time in YYYY-MM-DDTHH:mm format');
  }

  const parsed = parseLocalDateTime(trimmed);
  if (!parsed) {
    throw new Error('Expected a valid local date and time');
  }

  return `${match[1]}-${match[2]}-${match[3]}T${match[4]}:${match[5]}:${match[6] ?? '00'}${match[7] ? `.${match[7]}` : ''}`;
}

export function startOfLocalDay(value: Date): Date {
  const result = new Date(value.getTime());
  result.setHours(0, 0, 0, 0);
  return result;
}

/** Return the Monday at the start of the week containing the supplied date. */
export function startOfLocalWeek(value: Date): Date {
  const result = startOfLocalDay(value);
  const daysSinceMonday = (result.getDay() + 6) % 7;
  result.setDate(result.getDate() - daysSinceMonday);
  return result;
}

export function startOfLocalMonth(value: Date): Date {
  const result = startOfLocalDay(value);
  result.setDate(1);
  return result;
}

export function startOfLocalYear(value: Date): Date {
  const result = startOfLocalDay(value);
  result.setMonth(0, 1);
  return result;
}

/** Round a floating point total to the nearest cent for display. */
export function roundToCents(value: number): number {
  if (!Number.isFinite(value)) {
    return 0;
  }

  return Math.round((value + Number.EPSILON) * 100) / 100;
}

export function calculateExpenseTotal(transactions: Transaction[]): number {
  const total = transactions
    .filter(transaction => transaction.type === TransactionType.EXPENSE)
    .reduce((sum, transaction) => sum + Number(transaction.amount), 0);

  return roundToCents(total);
}
