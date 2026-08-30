import { CommonModule } from '@angular/common';
import { Component, OnDestroy, OnInit } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, Params, Router, RouterModule } from '@angular/router';
import { merge, of, Subject, forkJoin } from 'rxjs';
import { catchError, distinctUntilChanged, map, switchMap, takeUntil } from 'rxjs/operators';
import { Account, Category, PagedResult, TransactionQuery, TransactionRecord } from '../../models/finance.model';
import { AccountService } from '../../services/account.service';
import { CategoryService } from '../../services/category.service';
import { NotificationService } from '../../services/notification.service';
import { TransactionService } from '../../services/transaction.service';
import { MoneyPipe } from '../../pipes/money.pipe';
import { LocalDatePipe } from '../../pipes/local-date.pipe';
import { AccessibleModalDirective } from '../../shared/accessible-modal.directive';

@Component({
  selector: 'app-transactions-page',
  standalone: true,
  imports: [CommonModule, FormsModule, RouterModule, MoneyPipe, LocalDatePipe, AccessibleModalDirective],
  templateUrl: './transactions-page.component.html',
  styleUrls: []
})
export class TransactionsPageComponent implements OnInit, OnDestroy {
  readonly sortFields = ['date', 'amount', 'description', 'type', 'category', 'createdAt', 'updatedAt', 'status'] as const;
  readonly pageSizes = [10, 20, 50, 100];
  transactions: TransactionRecord[] = [];
  accounts: Account[] = [];
  activeAccounts: Account[] = [];
  categories: Category[] = [];
  loading = true;
  error = '';
  total = 0;
  page = 0;
  size = 20;
  totalPages = 0;
  query: TransactionQuery = { page: 0, size: 20, sort: 'date', direction: 'desc' };
  search = '';
  filterType = '';
  filterStatus = '';
  filterAccount = '';
  filterCategory = '';
  filterFrom = '';
  filterTo = '';
  showTrash = false;
  sort = 'date';
  direction: 'asc' | 'desc' = 'desc';
  showTransfer = false;
  transfer = { fromAccountId: '', toAccountId: '', amount: '', date: this.defaultDateTime(), description: '', notes: '' };
  private readonly destroyed = new Subject<void>();
  private readonly refresh = new Subject<void>();
  private currentQueryParams: Params = {};

  constructor(
    private readonly transactionService: TransactionService,
    private readonly accountService: AccountService,
    private readonly categoryService: CategoryService,
    private readonly router: Router,
    private readonly route: ActivatedRoute,
    private readonly notifications: NotificationService
  ) {}

  ngOnInit(): void {
    this.currentQueryParams = this.route.snapshot.queryParams;
    const routeParams$ = this.route.queryParams.pipe(
      distinctUntilChanged((a, b) => JSON.stringify(a) === JSON.stringify(b))
    );
    const refreshParams$ = this.refresh.pipe(map(() => this.currentQueryParams));
    merge(routeParams$, refreshParams$).pipe(
      map(params => this.readQueryState(params)),
      switchMap(() => {
        this.loading = true;
        this.error = '';
        this.query = this.buildQuery();
        return this.transactionService.query(this.query).pipe(catchError(() => of(null)));
      }),
      takeUntil(this.destroyed)
    ).subscribe(result => this.handleResult(result));

    forkJoin({
      accounts: this.accountService.list(true).pipe(catchError(() => of([]))),
      categories: this.categoryService.list().pipe(catchError(() => of([])))
    }).pipe(takeUntil(this.destroyed)).subscribe(({ accounts, categories }) => {
      // History needs archived account names, while action selectors use only active accounts.
      this.accounts = accounts;
      this.activeAccounts = accounts.filter(account => account.archived !== true);
      this.categories = categories.filter(category => category.archived !== true);
    });
  }

  ngOnDestroy(): void {
    this.destroyed.next();
    this.destroyed.complete();
    this.refresh.complete();
  }

  load(): void { this.refresh.next(); }

  applyFilters(): void {
    const params: Record<string, string | number | boolean> = { page: 0, size: this.size, sort: this.sort, direction: this.direction, includeDeleted: this.showTrash };
    if (this.search.trim()) params['q'] = this.search.trim().slice(0, 120);
    if (this.filterType) params['type'] = this.filterType;
    if (this.filterStatus) params['status'] = this.filterStatus;
    if (this.filterAccount) params['accountId'] = this.filterAccount;
    if (this.filterCategory) params['categoryId'] = this.filterCategory;
    if (this.filterFrom) params['from'] = this.filterFrom;
    if (this.filterTo) params['to'] = this.filterTo;
    void this.router.navigate([], { relativeTo: this.route, queryParams: params, queryParamsHandling: '' });
  }

  clearFilters(): void {
    this.search = '';
    this.filterType = '';
    this.filterStatus = '';
    this.filterAccount = '';
    this.filterCategory = '';
    this.filterFrom = '';
    this.filterTo = '';
    this.showTrash = false;
    this.applyFilters();
  }

  toggleTrash(): void {
    this.showTrash = !this.showTrash;
    this.applyFilters();
  }

  changeSort(field: string): void {
    if (!this.sortFields.includes(field as typeof this.sortFields[number])) return;
    if (this.sort === field) this.direction = this.direction === 'asc' ? 'desc' : 'asc';
    else {
      this.sort = field;
      this.direction = field === 'date' ? 'desc' : 'asc';
    }
    this.applyFilters();
  }

  sortLabel(field: string, label: string): string { return `Sort by ${label}, ${this.sort === field ? this.direction : 'not active'}`; }
  pageBack(): void { if (this.page > 0) this.goToPage(this.page - 1); }
  pageForward(): void { if (this.page + 1 < this.totalPages) this.goToPage(this.page + 1); }
  goToPage(page: number): void { void this.router.navigate([], { relativeTo: this.route, queryParams: { ...this.route.snapshot.queryParams, page: Math.max(0, Math.trunc(page)) } }); }
  accountName(id?: number): string { return this.accounts.find(item => item.id === id)?.name || 'Unassigned'; }
  categoryName(record: TransactionRecord): string { return record.category || this.categories.find(item => item.id === record.categoryId)?.name || 'Uncategorised'; }
  amount(record: TransactionRecord): number { return record.type === 'INCOME' ? Math.abs(record.amount) : -Math.abs(record.amount); }
  tags(record: TransactionRecord): string[] { return Array.isArray(record.tags) ? record.tags : String(record.tags || '').split(',').map(tag => tag.trim()).filter(Boolean); }
  isDeleted(record: TransactionRecord): boolean { return record.deleted === true; }
  isTransfer(record: TransactionRecord): boolean { return record.transferGroupId !== undefined && record.transferGroupId !== null && String(record.transferGroupId).trim() !== ''; }
  transferGroupId(record: TransactionRecord): string | null { return this.isTransfer(record) ? String(record.transferGroupId) : null; }

  openTransfer(): void { this.showTransfer = true; this.transfer.date = this.defaultDateTime(); }

  submitTransfer(): void {
    const from = Number(this.transfer.fromAccountId);
    const to = Number(this.transfer.toAccountId);
    const amount = Number(this.transfer.amount);
    if (!from || !to || from === to || !Number.isFinite(amount) || amount <= 0 || !this.transfer.date) {
      this.notifications.warning('Transfer needs attention', 'Choose two different accounts and enter a positive amount.');
      return;
    }
    this.loading = true;
    const date = this.transfer.date.length === 10 ? `${this.transfer.date}T12:00:00` : (this.transfer.date.length === 16 ? `${this.transfer.date}:00` : this.transfer.date);
    this.transactionService.transfer({ fromAccountId: from, toAccountId: to, amount, date, description: this.transfer.description.trim() || 'Account transfer', notes: this.transfer.notes.trim() }).subscribe({
      next: () => { this.notifications.success('Transfer recorded'); this.showTransfer = false; this.resetTransfer(); this.load(); },
      error: () => { this.loading = false; this.notifications.error('Transfer failed', 'Nothing was changed. Try again.'); }
    });
  }

  delete(record: TransactionRecord): void {
    if (this.isDeleted(record)) return;
    const groupId = this.transferGroupId(record);
    if (groupId) {
      this.transactionService.deleteTransfer(groupId).subscribe({
        next: () => {
          this.notifications.show('info', 'Transfer moved to trash', 'Both transfer legs were removed. You can restore the transfer.', { label: 'Undo', run: () => this.restoreTransfer(groupId) });
          this.load();
        },
        error: () => this.notifications.error('Could not delete transfer', 'Nothing was changed. Try again.')
      });
      return;
    }
    if (record.id == null) return;
    this.transactionService.deleteRecord(record.id).subscribe({
      next: () => {
        this.notifications.show('info', 'Transaction moved to trash', 'You can restore it for a short time.', { label: 'Undo', run: () => this.restore(record) });
        this.load();
      },
      error: () => this.notifications.error('Could not delete transaction', 'Try again or check your connection.')
    });
  }

  restore(record: TransactionRecord): void {
    if (this.isTransfer(record)) {
      const groupId = this.transferGroupId(record);
      if (groupId) this.restoreTransfer(groupId);
      return;
    }
    if (record.id == null) return;
    this.transactionService.restore(record.id).subscribe({
      next: () => { this.notifications.success('Transaction restored'); this.load(); },
      error: () => this.notifications.error('Could not restore transaction')
    });
  }

  restoreTransfer(groupId: string): void {
    this.transactionService.restoreTransfer(groupId).subscribe({
      next: () => { this.notifications.success('Transfer restored'); this.load(); },
      error: () => this.notifications.error('Could not restore transfer')
    });
  }

  private handleResult(result: PagedResult<TransactionRecord> | null): void {
    if (!result) {
      this.transactions = [];
      this.total = 0;
      this.totalPages = 0;
      this.error = 'Transactions are unavailable. Check the local API and try again.';
      this.loading = false;
      return;
    }
    this.transactions = result.items ?? [];
    this.total = Number(result.total ?? this.transactions.length);
    this.page = this.safePage(result.page, this.page);
    this.size = this.safeSize(result.size, this.size);
    this.totalPages = Math.max(0, Number(result.totalPages ?? Math.ceil(this.total / this.size)));
    this.loading = false;
    const lastPage = Math.max(0, this.totalPages - 1);
    if (this.page > lastPage) this.goToPage(lastPage);
  }

  private readQueryState(params: Params): void {
    this.currentQueryParams = params;
    this.search = this.param(params, 'q').slice(0, 120);
    const type = this.param(params, 'type').toUpperCase();
    this.filterType = type === 'INCOME' || type === 'EXPENSE' ? type : '';
    const status = this.param(params, 'status').toUpperCase();
    this.filterStatus = ['CLEARED', 'PENDING', 'RECONCILED'].includes(status) ? status : '';
    this.filterAccount = this.safeIdString(params['accountId']);
    this.filterCategory = this.safeIdString(params['categoryId']);
    this.filterFrom = this.safeDate(this.param(params, 'from'));
    this.filterTo = this.safeDate(this.param(params, 'to'));
    this.page = this.safePage(params['page'], 0);
    this.size = this.safeSize(params['size'], 20);
    const sort = this.param(params, 'sort');
    this.sort = this.sortFields.includes(sort as typeof this.sortFields[number]) ? sort : 'date';
    this.direction = this.param(params, 'direction').toLowerCase() === 'asc' ? 'asc' : 'desc';
    this.showTrash = this.param(params, 'includeDeleted').toLowerCase() === 'true';
  }

  private buildQuery(): TransactionQuery {
    return {
      q: this.search.trim() || undefined,
      type: this.filterType || undefined,
      status: this.filterStatus || undefined,
      accountId: this.filterAccount ? Number(this.filterAccount) : undefined,
      categoryId: this.filterCategory ? Number(this.filterCategory) : undefined,
      from: this.filterFrom || undefined,
      to: this.filterTo || undefined,
      page: this.page,
      size: this.size,
      sort: this.sort,
      direction: this.direction,
      includeDeleted: this.showTrash
    };
  }

  private param(params: Params, key: string): string { return Array.isArray(params[key]) ? String(params[key][0] ?? '') : String(params[key] ?? ''); }
  private safeIdString(value: unknown): string { const id = Number(Array.isArray(value) ? value[0] : value); return Number.isInteger(id) && id > 0 ? String(id) : ''; }
  private safeDate(value: string): string { return /^\d{4}-\d{2}-\d{2}$/.test(value) ? value : ''; }
  private safePage(value: unknown, fallback: number): number { const page = Number(Array.isArray(value) ? value[0] : value); return Number.isInteger(page) && page >= 0 ? page : fallback; }
  private safeSize(value: unknown, fallback: number): number { const size = Number(Array.isArray(value) ? value[0] : value); return Number.isInteger(size) && size >= 1 && size <= 100 ? size : fallback; }
  private resetTransfer(): void { this.transfer = { fromAccountId: '', toAccountId: '', amount: '', date: this.defaultDateTime(), description: '', notes: '' }; }
  private defaultDateTime(): string { const date = new Date(); return `${this.today()}T${String(date.getHours()).padStart(2, '0')}:${String(date.getMinutes()).padStart(2, '0')}`; }
  private today(): string { const date = new Date(); return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}-${String(date.getDate()).padStart(2, '0')}`; }
}
