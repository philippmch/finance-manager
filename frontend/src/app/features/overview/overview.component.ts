import { CommonModule } from '@angular/common';
import { Component, OnInit } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterModule } from '@angular/router';
import { forkJoin, of } from 'rxjs';
import { catchError } from 'rxjs/operators';
import { Account, BudgetProgress, RecurringRule, ReportsOverview, TransactionRecord } from '../../models/finance.model';
import { AccountService } from '../../services/account.service';
import { BudgetService } from '../../services/budget.service';
import { RecurringService } from '../../services/recurring.service';
import { ReportService } from '../../services/report.service';
import { SettingsService } from '../../services/settings.service';
import { TransactionService } from '../../services/transaction.service';
import { MoneyPipe } from '../../pipes/money.pipe';
import { formatDateWithLocale, LocalDatePipe } from '../../pipes/local-date.pipe';
import { parseLocalDate } from '../../utils/date-time.util';

interface TrendBar { label: string; income: number; expense: number; net: number; height: number; }

@Component({
  selector: 'app-overview',
  standalone: true,
  imports: [CommonModule, FormsModule, RouterModule, MoneyPipe, LocalDatePipe],
  templateUrl: './overview.component.html',
  styleUrls: []
})
export class OverviewComponent implements OnInit {
  period = this.currentMonth();
  loading = true;
  error = '';
  report: ReportsOverview | null = null;
  accounts: Account[] = [];
  budgets: BudgetProgress[] = [];
  recurring: RecurringRule[] = [];
  recent: TransactionRecord[] = [];
  readonly math = Math;

  constructor(
    private readonly reports: ReportService,
    private readonly accountService: AccountService,
    private readonly budgetService: BudgetService,
    private readonly recurringService: RecurringService,
    private readonly transactions: TransactionService,
    readonly settings: SettingsService
  ) {}

  ngOnInit(): void {
    this.settings.load().subscribe({ error: () => undefined });
    this.load();
  }

  load(): void {
    const { from, to } = this.rangeForMonth(this.period);
    this.loading = true;
    this.error = '';
    forkJoin({
      report: this.reports.overview(from, to).pipe(catchError(() => of(null))),
      accounts: this.accountService.list().pipe(catchError(() => of([]))),
      budgets: this.budgetService.progress(this.period).pipe(catchError(() => of([]))),
      recurring: this.recurringService.list().pipe(catchError(() => of([]))),
      recent: this.transactions.query({ page: 0, size: 5, sort: 'date', direction: 'desc' }).pipe(catchError(() => of({ items: [], total: 0, page: 0, size: 5, totalPages: 0 })))
    }).subscribe(({ report, accounts, budgets, recurring, recent }) => {
      this.report = report;
      this.accounts = accounts;
      this.budgets = budgets;
      this.recurring = recurring.filter(item => item.active !== false).sort((a, b) => this.dueDate(a).localeCompare(this.dueDate(b))).slice(0, 4);
      this.recent = recent.items;
      this.loading = false;
      if (!report && !accounts.length && !recent.items.length) this.error = 'Overview data is unavailable. Check the local API and try again.';
    });
  }

  get netWorth(): number { return this.accounts.reduce((sum, account) => sum + Number(account.currentBalance ?? account.openingBalance ?? 0), 0); }
  get accountCurrencies(): string[] { return [...new Set(this.accounts.map(account => String(account.currency || this.settings.currencyCode()).toUpperCase()))]; }
  get hasMixedCurrencies(): boolean { return this.accountCurrencies.length > 1; }
  get netWorthCurrency(): string | null { return this.hasMixedCurrencies ? null : (this.accountCurrencies[0] || this.settings.currencyCode()); }
  get income(): number { return Number(this.report?.income ?? 0); }
  get expenses(): number { return Number(this.report?.expenses ?? 0); }
  get netCashFlow(): number { return Number(this.report?.netCashFlow ?? this.income - this.expenses); }
  get savingsRate(): number { return this.income > 0 ? Math.round((this.netCashFlow / this.income) * 100) : 0; }
  get trend(): TrendBar[] {
    const points = this.report?.trend ?? [];
    return points.map(point => ({ label: point.label, income: point.income, expense: point.expenses, net: point.net ?? point.income - point.expenses, height: Math.max(8, Math.round((Math.max(point.income, point.expenses) / this.maxTrend) * 100)) }));
  }
  get maxTrend(): number { return Math.max(...(this.report?.trend ?? []).map(point => Math.max(point.income, point.expenses)), 1); }
  trendHeight(value: number): number { return Number.isFinite(value) ? Math.max(0, Math.min(100, (Math.max(0, value) / this.maxTrend) * 100)) : 0; }
  get categoryBreakdown() { return (this.report?.categories ?? []).slice(0, 5); }
  get totalBudget(): number { return this.budgets.reduce((sum, budget) => sum + Number(budget.amount || 0), 0); }
  get totalSpent(): number { return this.budgets.reduce((sum, budget) => sum + Number(budget.spent || 0), 0); }
  formatDate(value: string): string {
    const date = parseLocalDate(value);
    return date ? formatDateWithLocale(date, { month: 'short', day: 'numeric' }, this.settings.settings().locale) : '—';
  }
  periodLabel(): string { const [year, month] = this.period.split('-').map(Number); return formatDateWithLocale(new Date(year, month - 1, 1), { month: 'long', year: 'numeric' }, this.settings.settings().locale); }
  signedAmount(transaction: TransactionRecord): number { return transaction.type === 'INCOME' ? Math.abs(transaction.amount) : -Math.abs(transaction.amount); }
  dueDate(item: RecurringRule): string { return item.nextDueDate || item.nextDate || ''; }
  isTransfer(transaction: TransactionRecord): boolean { return transaction.transferGroupId !== undefined && transaction.transferGroupId !== null && String(transaction.transferGroupId).trim() !== ''; }
  private rangeForMonth(value: string): { from: string; to: string } {
    const [year, month] = value.split('-').map(Number);
    const from = new Date(year, month - 1, 1);
    const to = new Date(year, month, 0);
    return { from: this.isoDate(from), to: this.isoDate(to) };
  }
  private isoDate(value: Date): string { return `${value.getFullYear()}-${String(value.getMonth() + 1).padStart(2, '0')}-${String(value.getDate()).padStart(2, '0')}`; }
  private currentMonth(): string { const date = new Date(); return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}`; }
}
