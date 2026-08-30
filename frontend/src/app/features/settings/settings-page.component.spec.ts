import { FormBuilder } from '@angular/forms';
import { of, throwError } from 'rxjs';
import { DataService } from '../../services/data.service';
import { NotificationService } from '../../services/notification.service';
import { DEFAULT_SETTINGS, SettingsService } from '../../services/settings.service';
import { SettingsPageComponent } from './settings-page.component';

describe('SettingsPageComponent', () => {
  let component: SettingsPageComponent;
  let settings: jasmine.SpyObj<SettingsService>;
  let data: jasmine.SpyObj<DataService>;
  let notifications: jasmine.SpyObj<NotificationService>;

  const validBackup = (): string => JSON.stringify({
    format: 'finance-manager-backup', version: 1,
    accounts: [{ id: 1 }], categories: [{ id: 2 }], transactions: [], budgets: [], recurringRules: [], savingsGoals: [],
    settings: { currency: 'EUR', locale: 'en-IE', firstDayOfWeek: 1, theme: 'SYSTEM' }
  });

  beforeEach(() => {
    settings = jasmine.createSpyObj<SettingsService>('SettingsService', ['load', 'reload', 'update']);
    settings.load.and.returnValue(of(DEFAULT_SETTINGS));
    settings.reload.and.returnValue(of(DEFAULT_SETTINGS));
    settings.update.and.returnValue(of(DEFAULT_SETTINGS));
    data = jasmine.createSpyObj<DataService>('DataService', ['exportJson', 'restoreJson']);
    notifications = jasmine.createSpyObj<NotificationService>('NotificationService', ['error', 'success', 'warning']);
    component = new SettingsPageComponent(settings, data, new FormBuilder(), notifications);
  });

  it('rejects empty, malformed, wrong marker/version, missing arrays, and null settings', () => {
    expect(() => component.parseAndValidateBackup('')).toThrowError('The backup file is empty.');
    expect(() => component.parseAndValidateBackup('{')).toThrowError('The backup file is not valid JSON.');
    expect(() => component.parseAndValidateBackup(JSON.stringify({ format: 'other', version: 1 }))).toThrowError('Backup format is unsupported.');
    expect(() => component.parseAndValidateBackup(JSON.stringify({ format: 'finance-manager-backup', version: 2 }))).toThrowError('Backup version is unsupported.');
    expect(() => component.parseAndValidateBackup(JSON.stringify({ format: 'finance-manager-backup', version: 1, settings: {} }))).toThrowError("Backup field 'accounts' must be an array.");
    const nullSettings = JSON.parse(validBackup()) as Record<string, unknown>;
    nullSettings['settings'] = null;
    expect(() => component.parseAndValidateBackup(JSON.stringify(nullSettings))).toThrowError('Backup settings must be an object.');
  });

  it('accepts a valid replacement and provides all record counts for review', () => {
    const parsed = component.parseAndValidateBackup(validBackup());
    component.restoreCandidate = parsed;
    component.restoreSummary = component.summariseBackup(parsed);
    expect(component.restoreSummary).toEqual({ accounts: 1, categories: 1, transactions: 0, budgets: 0, recurringRules: 0, savingsGoals: 0 });
    expect(parsed.settings).toEqual(jasmine.any(Object));
  });

  it('cancels a pending restore without calling the API', () => {
    component.restoreCandidate = component.parseAndValidateBackup(validBackup());
    component.restoreDialog = true;
    component.cancelRestore();
    expect(component.restoreDialog).toBeFalse();
    expect(component.restoreCandidate).toBeNull();
    expect(data.restoreJson).not.toHaveBeenCalled();
  });

  it('restores directly through the server contract and does not download an automatic backup', () => {
    const parsed = component.parseAndValidateBackup(validBackup());
    component.restoreCandidate = parsed;
    data.restoreJson.and.returnValue(of(void 0));
    const restoredSettings = { currency: 'GBP', locale: 'en-GB', firstDayOfWeek: 7, theme: 'DARK' as const };
    settings.reload.and.returnValue(of(restoredSettings));
    spyOn<any>(component, 'download');

    component.restoreJson();

    expect(data.exportJson).not.toHaveBeenCalled();
    expect((component as any).download).not.toHaveBeenCalled();
    expect(data.restoreJson).toHaveBeenCalledWith(parsed);
    expect(settings.reload).toHaveBeenCalledTimes(1);
    expect(component.form.getRawValue()).toEqual(restoredSettings);
    expect(component.restoreCandidate).toBeNull();
    expect(notifications.success).toHaveBeenCalledWith('Backup restored', 'Ledger data restored; currency, locale, week-start, and theme settings are active across the app.');
  });

  it('surfaces the backend restore failure without leaking the error object', () => {
    const parsed = component.parseAndValidateBackup(validBackup());
    component.restoreCandidate = parsed;
    const failure = { error: { detail: 'Unable to create durable snapshot in backups' } };
    data.restoreJson.and.returnValue(throwError(() => failure));

    component.restoreJson();

    expect(data.restoreJson).toHaveBeenCalledWith(parsed);
    expect(notifications.error).toHaveBeenCalledWith('Restore stopped', jasmine.stringContaining('Unable to create durable snapshot in backups'));
    expect(notifications.error.calls.mostRecent().args[1]).not.toContain('[object Object]');
    expect(component.restoreCandidate).toBe(parsed);
  });

  it('reports when data restores but the settings refresh fails', () => {
    const parsed = component.parseAndValidateBackup(validBackup());
    component.restoreCandidate = parsed;
    data.restoreJson.and.returnValue(of(void 0));
    settings.reload.and.returnValue(throwError(() => ({ error: { detail: 'Settings endpoint unavailable' } })));

    component.restoreJson();

    expect(data.restoreJson).toHaveBeenCalledWith(parsed);
    expect(notifications.warning).toHaveBeenCalledWith('Backup restored; settings refresh failed', jasmine.stringContaining('Settings endpoint unavailable'));
    expect(notifications.warning.calls.mostRecent().args[1]).not.toContain('[object Object]');
    expect(component.restoreCandidate).toBeNull();
  });

  it('makes a currency conflict actionable instead of presenting a generic failure', () => {
    settings.update.and.returnValue(throwError(() => ({ error: { message: 'Settings currency must match the ledger currency' } })));
    component.form.setValue({ currency: 'USD', locale: 'en-IE', firstDayOfWeek: 1, theme: 'SYSTEM' });
    component.save();
    expect(notifications.error).toHaveBeenCalledWith('Could not save settings', jasmine.stringContaining('Currency can change only before monetary data exists'));
  });

  it('keeps the settings page in an error state when the persisted load fails, then recovers through retry', () => {
    const recoveredSettings = { currency: 'USD', locale: 'en-US', firstDayOfWeek: 7, theme: 'LIGHT' as const };
    settings.load.and.returnValues(
      throwError(() => ({ status: 503, error: { detail: 'Settings service unavailable' } })),
      of(recoveredSettings)
    );

    component.ngOnInit();

    expect(component.loading).toBeFalse();
    expect(component.error).toBe('Settings are unavailable.');

    component.retryLoad();

    expect(component.loading).toBeFalse();
    expect(component.error).toBe('');
    expect(component.form.getRawValue()).toEqual(recoveredSettings);
    expect(settings.load).toHaveBeenCalledTimes(2);
  });
});
