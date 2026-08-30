import { HttpClientTestingModule, HttpTestingController } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { DEFAULT_SETTINGS, SettingsService } from './settings.service';

describe('SettingsService', () => {
  let service: SettingsService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ imports: [HttpClientTestingModule], providers: [SettingsService] });
    service = TestBed.inject(SettingsService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('starts with safe defaults and normalises API settings', () => {
    expect(service.settings()).toEqual(DEFAULT_SETTINGS);
    service.load().subscribe();
    const request = http.expectOne('/api/settings');
    request.flush({ currency: 'USD', locale: 'en-US', firstDayOfWeek: 7, theme: 'dark', themeValue: 'DARK', weekStart: 'SUNDAY' });
    expect(service.settings()).toEqual({ currency: 'USD', locale: 'en-US', firstDayOfWeek: 7, theme: 'DARK' });
    expect(document.documentElement.dataset['theme']).toBe('dark');
  });

  it('shares an in-flight bootstrap request and serves the cached settings afterwards', () => {
    const first = service.load();
    const second = service.load();
    expect(first).toBe(second);

    let firstValue: unknown;
    let secondValue: unknown;
    first.subscribe(value => firstValue = value);
    second.subscribe(value => secondValue = value);
    const request = http.expectOne('/api/settings');
    request.flush({ currency: 'GBP', locale: 'en-GB', firstDayOfWeek: 1, theme: 'LIGHT' });

    expect(firstValue).toEqual(secondValue);
    expect(service.load()).not.toBe(first);
    service.load().subscribe(value => expect(value.currency).toBe('GBP'));
    http.expectNone('/api/settings');
  });

  it('persists the canonical firstDayOfWeek and uppercase theme shape', () => {
    service.update({ currency: 'GBP', firstDayOfWeek: 1, theme: 'LIGHT' }).subscribe();
    const request = http.expectOne('/api/settings');
    expect(request.request.body).toEqual({ ...DEFAULT_SETTINGS, currency: 'GBP', firstDayOfWeek: 1, theme: 'LIGHT' });
    request.flush({ currency: 'GBP', locale: 'en-IE', firstDayOfWeek: 1, theme: 'light' });
    expect(service.settings().theme).toBe('LIGHT');
  });

  it('force reloads restored settings and reapplies the theme globally', () => {
    service.load().subscribe();
    http.expectOne('/api/settings').flush({ currency: 'EUR', locale: 'en-IE', firstDayOfWeek: 1, theme: 'SYSTEM' });

    service.reload().subscribe(value => expect(value).toEqual({ currency: 'USD', locale: 'en-US', firstDayOfWeek: 7, theme: 'DARK' }));
    http.expectOne('/api/settings').flush({ currency: 'USD', locale: 'en-US', firstDayOfWeek: 7, theme: 'DARK' });

    expect(service.settings()).toEqual({ currency: 'USD', locale: 'en-US', firstDayOfWeek: 7, theme: 'DARK' });
    expect(document.documentElement.dataset['theme']).toBe('dark');
  });

  it('exposes initial load failures and can recover on a later load', () => {
    let failed = false;
    service.load().subscribe({ error: () => failed = true });
    http.expectOne('/api/settings').flush('unavailable', { status: 503, statusText: 'Service Unavailable' });

    expect(failed).toBeTrue();
    expect(service.loading()).toBeFalse();
    expect(service.settings()).toEqual(DEFAULT_SETTINGS);

    let recovered = '';
    service.load().subscribe(value => recovered = value.currency);
    http.expectOne('/api/settings').flush({ currency: 'GBP', locale: 'en-GB', firstDayOfWeek: 1, theme: 'LIGHT' });
    expect(recovered).toBe('GBP');
    expect(service.settings().currency).toBe('GBP');
  });
});
