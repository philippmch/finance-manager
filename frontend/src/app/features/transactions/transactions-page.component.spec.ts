import { FormBuilder } from '@angular/forms';
import { ActivatedRoute, Params, Router } from '@angular/router';
import { of, Subject } from 'rxjs';
import { Account, Category, PagedResult, TransactionRecord } from '../../models/finance.model';
import { AccountService } from '../../services/account.service';
import { CategoryService } from '../../services/category.service';
import { NotificationService } from '../../services/notification.service';
import { TransactionService } from '../../services/transaction.service';
import { TransactionsPageComponent } from './transactions-page.component';

describe('TransactionsPageComponent', () => {
  let component: TransactionsPageComponent;
  let transactionService: jasmine.SpyObj<TransactionService>;
  let accountService: jasmine.SpyObj<AccountService>;
  let categoryService: jasmine.SpyObj<CategoryService>;
  let router: jasmine.SpyObj<Router>;
  let notifications: jasmine.SpyObj<NotificationService>;
  let routeParams: Subject<Params>;
  let route: ActivatedRoute;

  const emptyPage = (page = 0): PagedResult<TransactionRecord> => ({ items: [], total: 0, page, size: 20, totalPages: 0 });
  const transfer: TransactionRecord = { id: 8, description: 'Move to savings', amount: 25, date: '2025-01-01T10:00:00', type: 'EXPENSE', transferGroupId: 'group-8' };

  beforeEach(() => {
    routeParams = new Subject<Params>();
    route = { queryParams: routeParams.asObservable(), snapshot: { queryParams: {} } } as unknown as ActivatedRoute;
    transactionService = jasmine.createSpyObj<TransactionService>('TransactionService', ['query', 'deleteRecord', 'restore', 'deleteTransfer', 'restoreTransfer']);
    accountService = jasmine.createSpyObj<AccountService>('AccountService', ['list']);
    categoryService = jasmine.createSpyObj<CategoryService>('CategoryService', ['list']);
    router = jasmine.createSpyObj<Router>('Router', ['navigate']);
    notifications = jasmine.createSpyObj<NotificationService>('NotificationService', ['show', 'success', 'error', 'warning']);
    accountService.list.and.returnValue(of([] as Account[]));
    categoryService.list.and.returnValue(of([] as Category[]));
    transactionService.query.and.returnValue(of(emptyPage()));
    router.navigate.and.returnValue(Promise.resolve(true));
    component = new TransactionsPageComponent(transactionService, accountService, categoryService, router, route, notifications);
  });

  afterEach(() => component.ngOnDestroy());

  it('cancels stale URL query responses and keeps the newest page', () => {
    const responses: Array<Subject<PagedResult<TransactionRecord>>> = [];
    transactionService.query.and.callFake(() => {
      const response = new Subject<PagedResult<TransactionRecord>>();
      responses.push(response);
      return response.asObservable();
    });
    component.ngOnInit();

    routeParams.next({ page: '0', size: '20', sort: 'date', direction: 'desc' });
    routeParams.next({ page: '1', size: '20', sort: 'amount', direction: 'asc' });
    expect(responses.length).toBe(2);

    responses[0].next({ items: [{ id: 1, description: 'stale', amount: 1, date: '2025-01-01', type: 'EXPENSE' }], total: 1, page: 0, size: 20, totalPages: 1 });
    expect(component.transactions).toEqual([]);
    responses[1].next({ items: [{ id: 2, description: 'fresh', amount: 2, date: '2025-01-02', type: 'EXPENSE' }], total: 1, page: 1, size: 20, totalPages: 2 });
    expect(component.transactions[0].description).toBe('fresh');
  });

  it('sanitises unsupported URL paging and sorting values before querying', () => {
    component.ngOnInit();
    routeParams.next({ q: '  a very long search ', page: '-5', size: '999', sort: 'drop-table', direction: 'sideways', accountId: 'not-an-id', from: 'yesterday' });

    const query = transactionService.query.calls.mostRecent().args[0]!;
    expect(query).toEqual(jasmine.objectContaining({ page: 0, size: 20, sort: 'date', direction: 'desc' }));
    expect(query.accountId).toBeUndefined();
    expect(query.from).toBeUndefined();
  });

  it('deletes and restores a transfer as one authoritative group', () => {
    transactionService.deleteTransfer.and.returnValue(of(void 0));
    transactionService.restoreTransfer.and.returnValue(of([]));
    component.ngOnInit();
    component.delete(transfer);

    expect(component.isTransfer(transfer)).toBeTrue();
    expect(transactionService.deleteTransfer).toHaveBeenCalledWith('group-8');
    expect(transactionService.deleteRecord).not.toHaveBeenCalled();
    expect(notifications.show).toHaveBeenCalled();
    const undo = notifications.show.calls.mostRecent().args[3];
    undo?.run();
    expect(transactionService.restoreTransfer).toHaveBeenCalledWith('group-8');
    expect(transactionService.restore).not.toHaveBeenCalled();
  });

  it('keeps the trash filter in the URL and restores deleted transfers atomically', () => {
    transactionService.restoreTransfer.and.returnValue(of([]));
    component.ngOnInit();
    routeParams.next({ includeDeleted: 'true', page: '0', size: '20', sort: 'date', direction: 'desc' });

    expect(component.showTrash).toBeTrue();
    expect(transactionService.query.calls.mostRecent().args[0]).toEqual(jasmine.objectContaining({ includeDeleted: true }));

    const deletedTransfer: TransactionRecord = { ...transfer, deleted: true };
    component.restore(deletedTransfer);

    expect(transactionService.restoreTransfer).toHaveBeenCalledWith('group-8');
    expect(transactionService.restore).not.toHaveBeenCalled();
    component.delete(deletedTransfer);
    expect(transactionService.deleteTransfer).not.toHaveBeenCalled();
    expect(transactionService.deleteRecord).not.toHaveBeenCalled();
  });

  it('keeps archived accounts visible in history but out of creation and transfer choices', () => {
    accountService.list.and.returnValue(of([
      { id: 1, name: 'Checking', type: 'CHECKING', currency: 'EUR', openingBalance: 0 },
      { id: 2, name: 'Old account', type: 'CASH', currency: 'EUR', openingBalance: 0, archived: true }
    ] as Account[]));
    categoryService.list.and.returnValue(of([
      { id: 1, name: 'Food', type: 'EXPENSE' },
      { id: 2, name: 'Old category', type: 'EXPENSE', archived: true }
    ] as Category[]));

    component.ngOnInit();

    expect(accountService.list).toHaveBeenCalledWith(true);
    expect(component.accounts.map(account => account.name)).toEqual(['Checking', 'Old account']);
    expect(component.accountName(2)).toBe('Old account');
    expect(component.accountName(999)).toBe('Unassigned');
    expect(component.activeAccounts.map(account => account.name)).toEqual(['Checking']);
    expect(component.categories.map(category => category.name)).toEqual(['Food']);
  });

  it('moves to the first page when an authoritative response says the requested page is gone', () => {
    transactionService.query.and.returnValue(of({ items: [], total: 0, page: 4, size: 20, totalPages: 0 }));
    component.ngOnInit();
    routeParams.next({ page: '4', size: '20', sort: 'date', direction: 'desc' });
    expect(router.navigate).toHaveBeenCalledWith([], jasmine.objectContaining({ queryParams: jasmine.objectContaining({ page: 0 }) }));
  });
});
