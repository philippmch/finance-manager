import { FormBuilder } from '@angular/forms';
import { of } from 'rxjs';
import { Account, BudgetProgress, Category, Goal } from '../../models/finance.model';
import { AccountService } from '../../services/account.service';
import { BudgetService } from '../../services/budget.service';
import { CategoryService } from '../../services/category.service';
import { GoalService } from '../../services/goal.service';
import { NotificationService } from '../../services/notification.service';
import { PlanningPageComponent } from './planning-page.component';

describe('PlanningPageComponent', () => {
  let component: PlanningPageComponent;
  let budgetService: jasmine.SpyObj<BudgetService>;
  let goalService: jasmine.SpyObj<GoalService>;
  let categoryService: jasmine.SpyObj<CategoryService>;
  let accountService: jasmine.SpyObj<AccountService>;
  let notifications: jasmine.SpyObj<NotificationService>;

  beforeEach(() => {
    budgetService = jasmine.createSpyObj<BudgetService>('BudgetService', ['progress', 'create', 'update', 'remove']);
    goalService = jasmine.createSpyObj<GoalService>('GoalService', ['list', 'create', 'update', 'archive', 'restore']);
    categoryService = jasmine.createSpyObj<CategoryService>('CategoryService', ['list']);
    accountService = jasmine.createSpyObj<AccountService>('AccountService', ['list']);
    notifications = jasmine.createSpyObj<NotificationService>('NotificationService', ['show', 'success', 'error']);
    budgetService.progress.and.returnValue(of([]));
    budgetService.create.and.returnValue(of({} as any));
    budgetService.update.and.returnValue(of({} as any));
    budgetService.remove.and.returnValue(of(void 0));
    goalService.list.and.returnValue(of([]));
    goalService.create.and.returnValue(of({} as any));
    goalService.update.and.returnValue(of({} as any));
    goalService.archive.and.returnValue(of(void 0));
    goalService.restore.and.returnValue(of({} as any));
    categoryService.list.and.returnValue(of([] as Category[]));
    accountService.list.and.returnValue(of([] as Account[]));
    component = new PlanningPageComponent(new FormBuilder(), budgetService, goalService, categoryService, accountService, notifications);
  });

  it('offers only active expense and BOTH categories to budgets', () => {
    component.categories = [
      { id: 1, name: 'Food', type: 'EXPENSE' },
      { id: 2, name: 'Salary', type: 'INCOME' },
      { id: 3, name: 'Shared', type: 'BOTH' },
      { id: 4, name: 'Old', type: 'EXPENSE', archived: true }
    ];
    expect(component.expenseCategories().map(category => category.id)).toEqual([1, 3]);
  });

  it('round-trips the rollover choice through the budget form', () => {
    component.categories = [{ id: 1, name: 'Food', type: 'EXPENSE' }];
    component.openBudget();
    component.budgetForm.setValue({ categoryId: 1, amount: '250', period: '2025-01', rollover: true });
    component.saveBudget();

    expect(budgetService.create).toHaveBeenCalledWith(jasmine.objectContaining({ categoryId: 1, amount: 250, period: '2025-01', rollover: true }));
  });

  it('requires an explicit confirmation state for removal and offers undo recreation', () => {
    const budget: BudgetProgress = { id: 7, categoryId: 1, categoryName: 'Food', amount: 250, period: '2025-01', spent: 20, remaining: 230, percent: 8, rollover: true };
    component.askRemoveBudget(budget);
    expect(budgetService.remove).not.toHaveBeenCalled();
    component.removeBudget();

    expect(budgetService.remove).toHaveBeenCalledWith(7);
    const undo = notifications.show.calls.mostRecent().args[3];
    undo?.run();
    expect(budgetService.create).toHaveBeenCalledWith(jasmine.objectContaining({ categoryId: 1, amount: 250, period: '2025-01', rollover: true }));
  });

  it('lists archived goals, blocks generic edit, and restores through a dedicated action', () => {
    const archived: Goal = { id: 9, name: 'Holiday', targetAmount: 1000, currentAmount: 100, archived: true, notes: 'Keep history' };
    component.goals = [archived];
    component.openGoal(archived);
    expect(component.editorOpen).toBeFalse();

    component.askRestoreGoal(archived);
    expect(component.pendingGoalRestore).toBe(archived);
    component.restoreGoal();
    expect(goalService.restore).toHaveBeenCalledWith(9);
  });
});
