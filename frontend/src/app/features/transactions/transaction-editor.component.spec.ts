import { FormBuilder } from '@angular/forms';
import { ActivatedRoute, Router } from '@angular/router';
import { of } from 'rxjs';
import { Account, Category, TransactionRecord } from '../../models/finance.model';
import { AccountService } from '../../services/account.service';
import { CategoryService } from '../../services/category.service';
import { NotificationService } from '../../services/notification.service';
import { SettingsService } from '../../services/settings.service';
import { TransactionService } from '../../services/transaction.service';
import { TransactionEditorComponent } from './transaction-editor.component';

describe('TransactionEditorComponent', () => {
  it('refuses to open a transfer row in the single-transaction editor', () => {
    const transfer: TransactionRecord = { id: 3, description: 'Matched move', amount: 10, date: '2025-01-01T10:00:00', type: 'EXPENSE', transferGroupId: 'g3' };
    const service = jasmine.createSpyObj<TransactionService>('TransactionService', ['getRecordById']);
    service.getRecordById.and.returnValue(of(transfer));
    const accounts = jasmine.createSpyObj<AccountService>('AccountService', ['list']);
    const categories = jasmine.createSpyObj<CategoryService>('CategoryService', ['list']);
    accounts.list.and.returnValue(of([] as Account[]));
    categories.list.and.returnValue(of([] as Category[]));
    const route = { snapshot: { paramMap: { get: () => '3' } } } as unknown as ActivatedRoute;
    const router = jasmine.createSpyObj<Router>('Router', ['navigate']);
    const notifications = jasmine.createSpyObj<NotificationService>('NotificationService', ['success']);
    const settings = { currencyCode: () => 'EUR' } as unknown as SettingsService;
    const component = new TransactionEditorComponent(new FormBuilder(), service, accounts, categories, route, router, notifications, settings);

    component.ngOnInit();

    expect(component.error).toContain('Transfers are managed as a group');
    expect(component.form.controls.description.value).toBe('');
  });

  it('keeps archived accounts out of the new transaction selector', () => {
    const service = jasmine.createSpyObj<TransactionService>('TransactionService', ['getRecordById']);
    const accounts = jasmine.createSpyObj<AccountService>('AccountService', ['list']);
    const categories = jasmine.createSpyObj<CategoryService>('CategoryService', ['list']);
    accounts.list.and.returnValue(of([
      { id: 1, name: 'Checking', type: 'CHECKING', currency: 'EUR', openingBalance: 0 },
      { id: 2, name: 'Old account', type: 'CASH', currency: 'EUR', openingBalance: 0, archived: true }
    ] as Account[]));
    categories.list.and.returnValue(of([] as Category[]));
    const route = { snapshot: { paramMap: { get: () => null } } } as unknown as ActivatedRoute;
    const router = jasmine.createSpyObj<Router>('Router', ['navigate']);
    const notifications = jasmine.createSpyObj<NotificationService>('NotificationService', ['success']);
    const settings = { currencyCode: () => 'EUR' } as unknown as SettingsService;
    const component = new TransactionEditorComponent(new FormBuilder(), service, accounts, categories, route, router, notifications, settings);

    component.ngOnInit();

    expect(component.accounts.map(account => account.name)).toEqual(['Checking']);
  });
});
