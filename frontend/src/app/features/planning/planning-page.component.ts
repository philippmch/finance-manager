import { CommonModule } from '@angular/common';
import { Component, OnInit } from '@angular/core';
import { FormBuilder, FormsModule, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterModule } from '@angular/router';
import { Account, Budget, BudgetProgress, Category, Goal } from '../../models/finance.model';
import { AccountService } from '../../services/account.service';
import { BudgetService } from '../../services/budget.service';
import { CategoryService } from '../../services/category.service';
import { GoalService } from '../../services/goal.service';
import { NotificationService } from '../../services/notification.service';
import { MoneyPipe } from '../../pipes/money.pipe';
import { LocalDatePipe } from '../../pipes/local-date.pipe';
import { AccessibleModalDirective } from '../../shared/accessible-modal.directive';

type PlanningTab = 'budgets' | 'goals';

@Component({ selector: 'app-planning-page', standalone: true, imports: [CommonModule, FormsModule, ReactiveFormsModule, RouterModule, MoneyPipe, LocalDatePipe, AccessibleModalDirective], templateUrl: './planning-page.component.html', styleUrls: ['./planning-page.component.scss'] })
export class PlanningPageComponent implements OnInit {
  tab: PlanningTab = 'budgets';
  period = this.currentMonth();
  budgets: BudgetProgress[] = [];
  goals: Goal[] = [];
  categories: Category[] = [];
  accounts: Account[] = [];
  loading = true;
  error = '';
  editorOpen = false;
  editingBudget: BudgetProgress | null = null;
  editingGoal: Goal | null = null;
  pendingBudgetRemove: BudgetProgress | null = null;
  pendingGoalArchive: Goal | null = null;
  pendingGoalRestore: Goal | null = null;
  readonly budgetForm = this.fb.group({ categoryId: this.fb.control<number | null>(null, Validators.required), amount: this.fb.nonNullable.control('', [Validators.required, Validators.min(0.01)]), period: this.fb.nonNullable.control(this.period, Validators.required), rollover: this.fb.nonNullable.control(false) });
  readonly goalForm = this.fb.group({ name: ['', [Validators.required, Validators.maxLength(100)]], targetAmount: this.fb.nonNullable.control('', [Validators.required, Validators.min(0.01)]), currentAmount: this.fb.nonNullable.control('0', [Validators.required, Validators.min(0)]), targetDate: this.fb.nonNullable.control(''), accountId: this.fb.control<number | null>(null), notes: this.fb.nonNullable.control('', Validators.maxLength(500)) });

  constructor(private readonly fb: FormBuilder, private readonly budgetService: BudgetService, private readonly goalService: GoalService, private readonly categoryService: CategoryService, private readonly accountService: AccountService, private readonly notifications: NotificationService) {}

  ngOnInit(): void {
    this.load();
    this.categoryService.list().subscribe({ next: categories => this.categories = categories, error: () => undefined });
    this.accountService.list().subscribe({ next: accounts => this.accounts = accounts, error: () => undefined });
  }

  load(): void {
    this.loading = true;
    this.error = '';
    this.budgetService.progress(this.period).subscribe({
      next: budgets => {
        this.budgets = budgets;
        this.goalService.list(true).subscribe({ next: goals => { this.goals = goals; this.loading = false; }, error: () => { this.loading = false; this.error = 'Goals are unavailable. Try again.'; } });
      },
      error: () => { this.loading = false; this.error = 'Planning data is unavailable. Try again.'; }
    });
  }

  expenseCategories(): Category[] { return this.categories.filter(category => category.archived !== true && (category.type === 'EXPENSE' || category.type === 'BOTH')); }

  openBudget(budget?: BudgetProgress): void {
    this.tab = 'budgets';
    this.editingBudget = budget ? { ...budget, id: budget.id ?? budget.budgetId } : null;
    this.editingGoal = null;
    this.budgetForm.reset({ categoryId: budget?.categoryId ?? null, amount: String(budget?.amount ?? ''), period: budget?.period || this.period, rollover: budget?.rollover ?? false });
    this.editorOpen = true;
  }

  openGoal(goal?: Goal): void {
    if (goal?.archived) return;
    this.tab = 'goals';
    this.editingGoal = goal || null;
    this.editingBudget = null;
    this.goalForm.reset({ name: goal?.name || '', targetAmount: String(goal?.targetAmount ?? ''), currentAmount: String(goal?.currentAmount ?? 0), targetDate: goal?.targetDate || '', accountId: goal?.accountId ?? null, notes: goal?.notes || '' });
    this.editorOpen = true;
  }

  saveBudget(): void {
    if (this.budgetForm.invalid) { this.budgetForm.markAllAsTouched(); return; }
    const value = this.budgetForm.getRawValue();
    const budget: Budget = { id: this.editingBudget?.id, categoryId: value.categoryId ?? undefined, amount: Number(value.amount), period: value.period, rollover: value.rollover };
    const request = this.editingBudget ? this.budgetService.update(budget) : this.budgetService.create(budget);
    request.subscribe({ next: () => { this.editorOpen = false; this.notifications.success(this.editingBudget ? 'Budget updated' : 'Budget created'); this.load(); }, error: () => this.notifications.error('Could not save budget') });
  }

  saveGoal(): void {
    if (this.goalForm.invalid) { this.goalForm.markAllAsTouched(); return; }
    const value = this.goalForm.getRawValue();
    const goal: Goal = { id: this.editingGoal?.id, name: String(value.name || '').trim(), targetAmount: Number(value.targetAmount), currentAmount: Number(value.currentAmount), targetDate: value.targetDate || undefined, accountId: value.accountId ?? undefined, notes: String(value.notes || '').trim() || undefined };
    const request = this.editingGoal ? this.goalService.update(goal) : this.goalService.create(goal);
    request.subscribe({ next: () => { this.editorOpen = false; this.notifications.success(this.editingGoal ? 'Goal updated' : 'Goal created'); this.load(); }, error: () => this.notifications.error('Could not save goal') });
  }

  askRemoveBudget(budget: BudgetProgress): void { this.pendingBudgetRemove = budget; }

  removeBudget(): void {
    const budget = this.pendingBudgetRemove;
    const id = budget?.id ?? budget?.budgetId;
    if (!budget || !id) return;
    const snapshot: Budget = { categoryId: budget.categoryId, amount: budget.amount, period: budget.period, rollover: budget.rollover };
    this.budgetService.remove(id).subscribe({
      next: () => { this.pendingBudgetRemove = null; this.notifications.show('info', 'Budget removed', 'You can undo this removal while this notice is visible.', { label: 'Undo', run: () => this.undoBudget(snapshot) }); this.load(); },
      error: () => this.notifications.error('Could not remove budget')
    });
  }

  private undoBudget(snapshot: Budget): void { this.budgetService.create(snapshot).subscribe({ next: () => { this.notifications.success('Budget restored'); this.load(); }, error: () => this.notifications.error('Could not restore budget') }); }

  askArchiveGoal(goal: Goal): void { if (!goal.archived) this.pendingGoalArchive = goal; }
  archiveGoal(): void { const goal = this.pendingGoalArchive; if (!goal?.id) return; this.goalService.archive(goal.id).subscribe({ next: () => { this.pendingGoalArchive = null; this.notifications.success('Goal archived'); this.load(); }, error: () => this.notifications.error('Could not archive goal') }); }
  askRestoreGoal(goal: Goal): void { if (goal.archived) this.pendingGoalRestore = goal; }
  restoreGoal(): void { const goal = this.pendingGoalRestore; if (!goal?.id) return; this.goalService.restore(goal.id).subscribe({ next: () => { this.pendingGoalRestore = null; this.notifications.success('Goal restored'); this.load(); }, error: () => this.notifications.error('Could not restore goal') }); }
  budgetPercent(budget: BudgetProgress): number { return Math.min(100, Math.max(0, Number(budget.percent ?? (budget.amount ? budget.spent / budget.amount * 100 : 0)))); }
  goalPercent(goal: Goal): number { return Math.min(100, Math.max(0, goal.targetAmount ? goal.currentAmount / goal.targetAmount * 100 : 0)); }
  periodLabel(): string { const [year, month] = this.period.split('-').map(Number); return new Date(year, month - 1, 1).toLocaleDateString(undefined, { month: 'long', year: 'numeric' }); }
  private currentMonth(): string { const date = new Date(); return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}`; }
}
