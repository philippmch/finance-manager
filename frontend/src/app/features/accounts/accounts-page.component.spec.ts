import { FormBuilder } from '@angular/forms';
import { of, throwError } from 'rxjs';
import { Account, AccountType } from '../../models/finance.model';
import { AccountService } from '../../services/account.service';
import { NotificationService } from '../../services/notification.service';
import { DEFAULT_SETTINGS, SettingsService } from '../../services/settings.service';
import { AccountsPageComponent } from './accounts-page.component';

describe('AccountsPageComponent recovery and debt guidance', () => {
  let component: AccountsPageComponent;
  let service: jasmine.SpyObj<AccountService>;
  let notifications: jasmine.SpyObj<NotificationService>;
  const settings = { currencyCode: () => 'EUR', settings: () => DEFAULT_SETTINGS, load: () => of(DEFAULT_SETTINGS) } as unknown as SettingsService;

  beforeEach(() => {
    service = jasmine.createSpyObj<AccountService>('AccountService', ['list', 'create', 'update', 'archive', 'restore']);
    notifications = jasmine.createSpyObj<NotificationService>('NotificationService', ['error', 'success']);
    service.list.and.returnValue(of([]));
    service.create.and.returnValue(of({} as Account));
    service.update.and.returnValue(of({} as Account));
    service.archive.and.returnValue(of(void 0));
    service.restore.and.returnValue(of({} as Account));
    component = new AccountsPageComponent(new FormBuilder(), service, notifications, settings);
  });

  it('shows the negative-balance guidance for CREDIT and LOAN accounts', () => {
    (['CREDIT', 'LOAN'] as AccountType[]).forEach(type => {
      component.form.controls.type.setValue(type);
      expect(component.isDebtType()).toBeTrue();
    });
    component.form.controls.type.setValue('CHECKING');
    expect(component.isDebtType()).toBeFalse();
  });

  it('does not open an archived account in the generic editor and restores explicitly', () => {
    const archived: Account = { id: 4, name: 'Old card', type: 'CREDIT', currency: 'EUR', openingBalance: -100, archived: true };
    component.openEdit(archived);
    expect(component.editorOpen).toBeFalse();
    component.askRestore(archived);
    component.restore();
    expect(service.restore).toHaveBeenCalledWith(4);
  });

  it('gives an actionable message when a non-zero account cannot be archived', () => {
    const account: Account = { id: 4, name: 'Main', type: 'CHECKING', currency: 'EUR', openingBalance: 100, currentBalance: 100 };
    service.archive.and.returnValue(throwError(() => new Error('non-zero')));
    component.askArchive(account);
    component.archive();
    expect(notifications.error).toHaveBeenCalledWith('Could not archive account', jasmine.stringContaining('Set the balance to zero first'));
  });

  it('preserves recurring-rule archive details without applying the active-account message', () => {
    const account: Account = { id: 4, name: 'Main', type: 'CHECKING', currency: 'EUR', openingBalance: 0, currentBalance: 0 };
    service.archive.and.returnValue(throwError(() => ({ error: { detail: 'Account is used by an active recurring rule; deactivate or move that rule first' } })));
    component.askArchive(account);
    component.archive();
    const detail = notifications.error.calls.mostRecent().args[1] as string;
    expect(detail).toContain('active recurring rule');
    expect(detail).toContain('deactivate or move');
    expect(detail).not.toContain('Keep at least one active account');
  });

  it('makes duplicate-name create failures actionable', () => {
    service.create.and.returnValue(throwError(() => ({ status: 409, error: { detail: 'An active account with that name already exists' } })));
    component.openNew();
    component.form.controls.name.setValue('Main');
    component.save();

    expect(notifications.error).toHaveBeenCalledWith('Could not save account', jasmine.stringContaining('Rename the conflicting active account'));
  });

  it('surfaces currency conflict details for account updates', () => {
    const account: Account = { id: 7, name: 'Main', type: 'CHECKING', currency: 'EUR', openingBalance: 0 };
    service.update.and.returnValue(throwError(() => ({ status: 409, error: { message: 'Account currency must match the ledger currency configured in settings (EUR)' } })));
    component.openEdit(account);
    component.save();

    expect(notifications.error).toHaveBeenCalledWith('Could not save account', jasmine.stringContaining('ledger currency'));
  });

  it('makes duplicate-name restore failures actionable', () => {
    const archived: Account = { id: 9, name: 'Main', type: 'CHECKING', currency: 'EUR', openingBalance: 0, archived: true };
    service.restore.and.returnValue(throwError(() => ({ status: 409, error: { detail: 'An active account with that name already exists' } })));
    component.askRestore(archived);
    component.restore();

    expect(notifications.error).toHaveBeenCalledWith('Could not restore account', jasmine.stringContaining('Rename the conflicting active account'));
  });
});
