import { Pipe, PipeTransform } from '@angular/core';
import { SettingsService } from '../services/settings.service';
import { DateTimeLike, parseLocalDate } from '../utils/date-time.util';

export const FALLBACK_LOCALE = 'en-US';

/**
 * Settings persisted by older clients may use an underscore between locale
 * subtags. Keep date formatting resilient to those values and to malformed
 * locale strings supplied by a user or an imported backup.
 */
export function normaliseLocale(locale: unknown, fallback = FALLBACK_LOCALE): string {
  const candidate = typeof locale === 'string' ? locale.trim().replace(/_/g, '-') : '';
  if (!candidate) return fallback;
  try {
    Intl.getCanonicalLocales(candidate);
    return candidate;
  } catch {
    return fallback;
  }
}

export function formatDateWithLocale(date: Date, options: Intl.DateTimeFormatOptions, locale: unknown): string {
  const resolvedLocale = normaliseLocale(locale);
  try {
    return new Intl.DateTimeFormat(resolvedLocale, options).format(date);
  } catch {
    return new Intl.DateTimeFormat(FALLBACK_LOCALE, options).format(date);
  }
}

@Pipe({ name: 'localDate', standalone: true, pure: false })
export class LocalDatePipe implements PipeTransform {
  constructor(private readonly settings: SettingsService) {}

  transform(value: DateTimeLike, format: 'medium' | 'day' | 'month' = 'medium', locale?: string): string {
    const date = parseLocalDate(value);
    if (!date) return '';
    const options: Intl.DateTimeFormatOptions = format === 'day'
      ? { day: '2-digit' }
      : format === 'month'
        ? { month: 'short' }
        : { year: 'numeric', month: 'short', day: 'numeric' };
    return formatDateWithLocale(date, options, locale || this.settings.settings().locale || FALLBACK_LOCALE);
  }
}
