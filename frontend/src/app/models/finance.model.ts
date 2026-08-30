export type EntityId = number | string;

export type TransactionType = 'INCOME' | 'EXPENSE';
export type TransactionStatus = 'CLEARED' | 'PENDING' | 'RECONCILED';
export type AccountType = 'CHECKING' | 'SAVINGS' | 'CASH' | 'CREDIT' | 'CREDIT_CARD' | 'INVESTMENT' | 'LOAN' | 'OTHER';
export type CategoryType = 'INCOME' | 'EXPENSE' | 'BOTH';
export type RecurrenceFrequency = 'DAILY' | 'WEEKLY' | 'MONTHLY' | 'YEARLY';

export interface Account {
  id?: number;
  name: string;
  type: AccountType | string;
  currency: string;
  openingBalance: number;
  currentBalance?: number;
  color?: string;
  archived?: boolean;
}

export interface Category {
  id?: number;
  name: string;
  type: CategoryType | string;
  color?: string;
  icon?: string;
  archived?: boolean;
}

export interface TransactionRecord {
  id?: number;
  description: string;
  amount: number;
  date: string;
  category?: string;
  categoryId?: number;
  type: TransactionType | string;
  accountId?: number;
  payee?: string;
  notes?: string;
  tags?: string[] | string;
  status?: TransactionStatus | string;
  transferGroupId?: string | number;
  recurrenceId?: number;
  /** Legacy alias accepted while older API deployments are upgraded. */
  recurringRuleId?: number;
  recurrenceDate?: string;
  createdAt?: string;
  updatedAt?: string;
  deleted?: boolean;
}

export interface TransactionQuery {
  q?: string;
  type?: string;
  accountId?: number;
  categoryId?: number;
  status?: string;
  from?: string;
  to?: string;
  page?: number;
  size?: number;
  sort?: string;
  direction?: 'asc' | 'desc' | string;
  includeDeleted?: boolean;
}

export interface PagedResult<T> {
  items: T[];
  total: number;
  page: number;
  size: number;
  totalPages: number;
}

export interface TransferRequest {
  fromAccountId: number;
  toAccountId: number;
  amount: number;
  date: string;
  description?: string;
  notes?: string;
}

export interface Budget {
  id?: number;
  /** Backend derives the display name from the linked category. */
  name?: string;
  categoryId?: number;
  categoryName?: string;
  amount: number;
  period: string;
  rollover?: boolean;
  color?: string;
  archived?: boolean;
}

export interface BudgetProgress extends Budget {
  budgetId?: number;
  spent: number;
  remaining: number;
  percent: number;
  overBudget?: boolean;
}

export interface RecurringRule {
  id?: number;
  description: string;
  amount: number;
  type: TransactionType | string;
  accountId?: number;
  categoryId?: number;
  categoryName?: string;
  frequency: RecurrenceFrequency | string;
  nextDueDate: string;
  /** Legacy alias accepted while older API deployments are upgraded. */
  nextDate?: string;
  endDate?: string;
  intervalValue?: number;
  intervalCount?: number;
  autoPost?: boolean;
  payee?: string;
  tags?: string[] | string;
  notes?: string;
  active?: boolean;
  archived?: boolean;
}

export interface Goal {
  id?: number;
  name: string;
  targetAmount: number;
  currentAmount: number;
  accountId?: number;
  targetDate?: string;
  color?: string;
  archived?: boolean;
  notes?: string;
}

export interface ReportSeriesPoint {
  label: string;
  income: number;
  expenses: number;
  net?: number;
}

export interface ReportBreakdown {
  id?: number;
  categoryId?: number;
  accountId?: number;
  label: string;
  amount: number;
  color?: string;
  currency?: string;
  percentage?: number;
}

export interface ReportsOverview {
  from: string;
  to: string;
  currency?: string;
  currencyPolicy?: string;
  income: number;
  expenses: number;
  netCashFlow: number;
  netWorth?: number;
  netWorthCurrency?: string;
  netWorthByCurrency?: Record<string, number>;
  savingsRate?: number;
  previousIncome?: number;
  previousExpenses?: number;
  previousNetCashFlow?: number;
  trend?: ReportSeriesPoint[];
  categories?: ReportBreakdown[];
  accounts?: ReportBreakdown[];
}

export interface AppSettings {
  currency: string;
  locale: string;
  firstDayOfWeek: number;
  theme: 'SYSTEM' | 'LIGHT' | 'DARK' | string;
}

export interface ImportPreview {
  rows: TransactionRecord[];
  preview?: TransactionRecord[];
  valid: number;
  invalid: number;
  duplicates: number;
  total?: number;
  accepted?: number;
  errors: string[];
}

export interface BackupDocument {
  format: 'finance-manager-backup';
  version: 1;
  accounts: unknown[];
  categories: unknown[];
  transactions: unknown[];
  budgets: unknown[];
  recurringRules: unknown[];
  savingsGoals: unknown[];
  settings: Record<string, unknown>;
  [key: string]: unknown;
}

export interface BackupSummary {
  accounts: number;
  categories: number;
  transactions: number;
  budgets: number;
  recurringRules: number;
  savingsGoals: number;
}
