import { Pipe, PipeTransform } from '@angular/core';
import { SettingsService } from '../services/settings.service';

@Pipe({ name: 'money', standalone: true, pure: false })
export class MoneyPipe implements PipeTransform {
  constructor(private readonly settings: SettingsService) {}

  transform(value: number | null | undefined, digits = '1.2-2', currency?: string): string {
    const amount = Number(value ?? 0);
    if (!Number.isFinite(amount)) {
      return '—';
    }

    const parsed = /^(\d+)\.(\d+)-(\d+)$/.exec(String(digits).trim());
    const minimumIntegerDigits = parsed ? Number(parsed[1]) : 1;
    const minimum = parsed ? Number(parsed[2]) : 2;
    const maximum = parsed ? Math.max(minimum, Number(parsed[3])) : 2;
    const currencyCode = String(currency || this.settings.currencyCode()).toUpperCase();
    try {
      return new Intl.NumberFormat(this.settings.settings().locale || 'en-US', {
        style: 'currency',
        currency: currencyCode,
        minimumIntegerDigits,
        minimumFractionDigits: Number.isFinite(minimum) ? minimum : 2,
        maximumFractionDigits: Number.isFinite(maximum) ? maximum : 2
      }).format(amount);
    } catch {
      return `${currencyCode} ${amount.toFixed(2)}`;
    }
  }
}
