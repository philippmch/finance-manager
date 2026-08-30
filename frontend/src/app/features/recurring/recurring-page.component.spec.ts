import { FormBuilder } from '@angular/forms';
import { of } from 'rxjs';
import { Account, Category, RecurringRule, TransactionRecord } from '../../models/finance.model';
import { AccountService } from '../../services/account.service';
import { CategoryService } from '../../services/category.service';
import { NotificationService } from '../../services/notification.service';
import { RecurringService } from '../../services/recurring.service';
import { RecurringPageComponent } from './recurring-page.component';

describe('RecurringPageComponent', () => {
  let component: RecurringPageComponent;
  let service: jasmine.SpyObj<RecurringService>;
  let accountService: jasmine.SpyObj<AccountService>;
  let categoryService: jasmine.SpyObj<CategoryService>;
  let notifications: jasmine.SpyObj<NotificationService>;

  beforeEach(() => {
    service = jasmine.createSpyObj<RecurringService>('RecurringService', ['list', 'create', 'update', 'remove', 'process']);
    accountService = jasmine.createSpyObj<AccountService>('AccountService', ['list']);
    categoryService = jasmine.createSpyObj<CategoryService>('CategoryService', ['list']);
    notifications = jasmine.createSpyObj<NotificationService>('NotificationService', ['show', 'success', 'info', 'error']);
    service.list.and.returnValue(of([]));
    service.create.and.returnValue(of({} as RecurringRule));
    service.update.and.returnValue(of({} as RecurringRule));
    service.remove.and.returnValue(of(void 0));
    service.process.and.returnValue(of([] as TransactionRecord[]));
    accountService.list.and.returnValue(of([] as Account[]));
    categoryService.list.and.returnValue(of([] as Category[]));
    component = new RecurringPageComponent(new FormBuilder(), service, accountService, categoryService, notifications);
  });

  it('filters categories by selected type and BOTH, clearing incompatible selections', () => {
    component.categories = [
      { id: 1, name: 'Food', type: 'EXPENSE' },
      { id: 2, name: 'Salary', type: 'INCOME' },
      { id: 3, name: 'Shared', type: 'BOTH' },
      { id: 4, name: 'Archived food', type: 'EXPENSE', archived: true }
    ];
    component.form.controls.categoryId.setValue(1);
    expect(component.visibleCategories().map(category => category.id)).toEqual([1, 3]);
    component.form.controls.type.setValue('INCOME');
    component.onTypeChange();
    expect(component.form.controls.categoryId.value).toBeNull();
    expect(component.visibleCategories().map(category => category.id)).toEqual([2, 3]);
  });

  it('sends canonical nextDueDate and preserves the checked-cleared semantics', () => {
    component.openNew();
    component.form.setValue({ description: 'Rent', amount: '900', type: 'EXPENSE', accountId: 1, categoryId: null, frequency: 'MONTHLY', intervalValue: 1, nextDueDate: '2025-01-05', endDate: '', autoPost: true, payee: 'Landlord', tags: 'home, fixed', notes: 'Lease' });
    component.save();

    expect(service.create).toHaveBeenCalledWith(jasmine.objectContaining({ nextDueDate: '2025-01-05', autoPost: true, tags: 'home,fixed', notes: 'Lease' }));
    expect(service.create.calls.mostRecent().args[0].nextDate).toBeUndefined();
  });

  it('explains cleared and pending outcomes after manual idempotent processing', () => {
    service.process.and.returnValue(of([{ id: 1 } as TransactionRecord]));
    component.processThroughToday();
    expect(notifications.info).toHaveBeenCalledWith('1 recurring entry posted', jasmine.stringContaining('CLEARED or PENDING'));
  });

  it('confirms removal and can recreate the removed schedule through undo', () => {
    const rule: RecurringRule = { id: 12, description: 'Gym', amount: 30, type: 'EXPENSE', frequency: 'MONTHLY', nextDueDate: '2025-01-10', accountId: 1, autoPost: false };
    component.askRemove(rule);
    expect(service.remove).not.toHaveBeenCalled();
    component.remove();
    expect(service.remove).toHaveBeenCalledWith(12);
    const undo = notifications.show.calls.mostRecent().args[3];
    undo?.run();
    expect(service.create).toHaveBeenCalledWith(jasmine.objectContaining({ description: 'Gym', nextDueDate: '2025-01-10', autoPost: false }));
  });
});
