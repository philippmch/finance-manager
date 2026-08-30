import { Injectable, signal } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable, of } from 'rxjs';
import { finalize, shareReplay, tap } from 'rxjs/operators';
import { AppSettings } from '../models/finance.model';

export const DEFAULT_SETTINGS: AppSettings = {
  currency: 'EUR',
  locale: 'en-IE',
  firstDayOfWeek: 1,
  theme: 'SYSTEM'
};

@Injectable({ providedIn: 'root' })
export class SettingsService {
  readonly settings = signal<AppSettings>(DEFAULT_SETTINGS);
  readonly loading = signal(false);

  private loaded = false;
  private inFlightLoad: Observable<AppSettings> | null = null;

  constructor(private readonly http: HttpClient) {}

  /**
   * Load settings once for the application. The shared request is important
   * during bootstrap: the shell and a directly opened feature can ask for
   * settings at the same time without racing two HTTP requests.
   */
  load(): Observable<AppSettings> {
    if (this.loaded) return of(this.settings());
    if (this.inFlightLoad) return this.inFlightLoad;

    this.loading.set(true);
    const request = this.http.get<AppSettings>('/api/settings').pipe(
      tap(value => {
        this.settings.set(this.normalise(value));
        this.applyTheme(this.settings().theme);
        this.loaded = true;
      }),
      finalize(() => {
        this.loading.set(false);
        this.inFlightLoad = null;
      }),
      shareReplay({ bufferSize: 1, refCount: false })
    );
    this.inFlightLoad = request;
    return request;
  }

  /**
   * Invalidate the cached value and fetch the persisted settings again. The
   * current value remains available to the rest of the shell while the
   * request is in flight; callers still receive an error if the refresh fails.
   */
  reload(): Observable<AppSettings> {
    this.loaded = false;
    return this.load();
  }

  update(value: Partial<AppSettings>) {
    const next = { ...this.settings(), ...value };
    return this.http.put<AppSettings>('/api/settings', next).pipe(
      tap(saved => {
        this.settings.set(this.normalise(saved));
        this.loaded = true;
        this.applyTheme(this.settings().theme);
      })
    );
  }

  currencyCode(): string { return this.settings().currency || DEFAULT_SETTINGS.currency; }

  private normalise(value: Partial<AppSettings> | null | undefined): AppSettings {
    const raw = value as (Partial<AppSettings> & { themeValue?: string }) | null | undefined;
    const theme = String(raw?.themeValue || raw?.theme || DEFAULT_SETTINGS.theme).toUpperCase();
    return {
      currency: String(raw?.currency || DEFAULT_SETTINGS.currency).toUpperCase(),
      locale: raw?.locale || DEFAULT_SETTINGS.locale,
      firstDayOfWeek: Number(raw?.firstDayOfWeek || DEFAULT_SETTINGS.firstDayOfWeek),
      theme: theme === 'LIGHT' || theme === 'DARK' ? theme : 'SYSTEM'
    };
  }

  private applyTheme(theme: string): void {
    document.documentElement.dataset['theme'] = String(theme || 'SYSTEM').toLowerCase();
  }
}
