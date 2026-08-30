import { signal } from '@angular/core';
import { AppSettings } from '../models/finance.model';
import { SettingsService } from '../services/settings.service';
import { LocalDatePipe } from './local-date.pipe';

describe('LocalDatePipe', () => {
  const settings = {
    settings: signal<AppSettings>({ currency: 'EUR', locale: 'de-DE', firstDayOfWeek: 1, theme: 'SYSTEM' })
  };
  const pipe = new LocalDatePipe(settings as unknown as SettingsService);

  it('uses the saved locale while preserving a LocalDate calendar value', () => {
    const expected = new Intl.DateTimeFormat('de-DE', { year: 'numeric', month: 'short', day: 'numeric' }).format(new Date(2025, 6, 1));
    expect(pipe.transform('2025-07-01')).toBe(expected);
  });

  it('allows an explicit locale override', () => {
    const expected = new Intl.DateTimeFormat('en-US', { year: 'numeric', month: 'short', day: 'numeric' }).format(new Date(2025, 6, 1));
    expect(pipe.transform('2025-07-01', 'medium', 'en-US')).toBe(expected);
  });

  it('normalises legacy underscore locales', () => {
    const expected = new Intl.DateTimeFormat('en-IE', { year: 'numeric', month: 'short', day: 'numeric' }).format(new Date(2025, 6, 1));
    expect(pipe.transform('2025-07-01', 'medium', 'en_IE')).toBe(expected);
  });

  it('falls back to a usable format for malformed locales', () => {
    const expected = new Intl.DateTimeFormat('en-US', { month: 'short' }).format(new Date(2025, 6, 1));
    expect(() => pipe.transform('2025-07-01', 'month', 'not a locale')).not.toThrow();
    expect(pipe.transform('2025-07-01', 'month', 'not a locale')).toBe(expected);
  });
});
