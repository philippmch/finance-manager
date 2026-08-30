import { CommonModule } from '@angular/common';
import { Component, OnInit } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterModule } from '@angular/router';
import { Account, AccountType } from '../../models/finance.model';
import { AccountService } from '../../services/account.service';
import { NotificationService } from '../../services/notification.service';
import { SettingsService } from '../../services/settings.service';
import { MoneyPipe } from '../../pipes/money.pipe';
import { AccessibleModalDirective } from '../../shared/accessible-modal.directive';

@Component({ selector: 'app-accounts-page', standalone: true, imports: [CommonModule, ReactiveFormsModule, RouterModule, MoneyPipe, AccessibleModalDirective], templateUrl: './accounts-page.component.html', styleUrls: ['./accounts-page.component.scss'] })
export class AccountsPageComponent implements OnInit {
  accounts: Account[] = [];
  loading = true;
  error = '';
  editorOpen = false;
  editing: Account | null = null;
  pendingArchive: Account | null = null;
  pendingRestore: Account | null = null;
  readonly types: AccountType[] = ['CHECKING', 'SAVINGS', 'CASH', 'CREDIT', 'INVESTMENT', 'LOAN'];
  readonly form = this.fb.group({ name: ['', [Validators.required, Validators.maxLength(100)]], type: this.fb.nonNullable.control<AccountType>('CHECKING', Validators.required), currency: this.fb.nonNullable.control('EUR', [Validators.required, Validators.maxLength(3)]), openingBalance: this.fb.nonNullable.control('0', [Validators.required, Validators.pattern(/^-?\d+(?:\.\d{1,2})?$/)]), color: this.fb.nonNullable.control('#197c68') });

  constructor(private readonly fb: FormBuilder, private readonly service: AccountService, private readonly notifications: NotificationService, readonly settings: SettingsService) {}

  ngOnInit(): void { this.load(); this.settings.load().subscribe({ error: () => undefined }); }
  load(): void { this.loading = true; this.service.list(true).subscribe({ next: accounts => { this.accounts = accounts; this.loading = false; this.error = ''; }, error: () => { this.loading = false; this.error = 'Accounts are unavailable. Try again.'; } }); }
  get totalBalance(): number { return this.accounts.filter(account => !account.archived).reduce((sum, account) => sum + Number(account.currentBalance ?? account.openingBalance ?? 0), 0); }
  get activeAccounts(): Account[] { return this.accounts.filter(account => !account.archived); }
  get archivedAccounts(): Account[] { return this.accounts.filter(account => account.archived); }
  get accountCurrencies(): string[] { return [...new Set(this.activeAccounts.map(account => String(account.currency || this.settings.currencyCode()).toUpperCase()))]; }
  get hasMixedCurrencies(): boolean { return this.accountCurrencies.length > 1; }
  get displayCurrency(): string { return this.accountCurrencies[0] || this.settings.currencyCode(); }
  openNew(): void { this.editing = null; this.form.reset({ name: '', type: 'CHECKING', currency: this.settings.currencyCode(), openingBalance: '0', color: '#197c68' }); this.editorOpen = true; }
  openEdit(account: Account): void { if (account.archived) return; this.editing = account; this.form.reset({ name: account.name, type: account.type as AccountType, currency: account.currency, openingBalance: String(account.openingBalance ?? 0), color: account.color || '#197c68' }); this.editorOpen = true; }
  save(): void { if (this.form.invalid) { this.form.markAllAsTouched(); return; } const value = this.form.getRawValue(); const currency = this.editing ? String(value.currency || this.settings.currencyCode()).toUpperCase() : this.settings.currencyCode(); const account: Account = { id: this.editing?.id, name: String(value.name || '').trim(), type: value.type, currency, openingBalance: Number(value.openingBalance), color: value.color, archived: this.editing?.archived }; const request = this.editing ? this.service.update(account) : this.service.create(account); request.subscribe({ next: () => { this.editorOpen = false; this.notifications.success(this.editing ? 'Account updated' : 'Account created'); this.load(); }, error: error => this.notifications.error('Could not save account', this.accountError(error, 'save')) }); }
  askArchive(account: Account): void { if (!account.archived) this.pendingArchive = account; }
  archive(): void { const account = this.pendingArchive; if (!account?.id) return; this.service.archive(account.id).subscribe({ next: () => { this.pendingArchive = null; this.notifications.success('Account archived'); this.load(); }, error: error => this.notifications.error('Could not archive account', this.archiveError(error)) }); }
  askRestore(account: Account): void { if (account.archived) this.pendingRestore = account; }
  restore(): void { const account = this.pendingRestore; if (!account?.id) return; this.service.restore(account.id).subscribe({ next: () => { this.pendingRestore = null; this.notifications.success('Account restored'); this.load(); }, error: error => this.notifications.error('Could not restore account', this.accountError(error, 'restore')) }); }
  isDebtType(): boolean { const type = this.form.controls.type.value; return type === 'CREDIT' || type === 'LOAN'; }
  invalid(name: keyof typeof this.form.controls): boolean { const control = this.form.controls[name]; return control.invalid && (control.touched || control.dirty); }
  private archiveError(error: unknown): string {
    const payload = (error as { error?: { detail?: unknown; message?: unknown } } | null)?.error;
    const detail = payload?.detail ?? payload?.message;
    if (typeof detail === 'string' && detail.trim()) {
      const message = detail.trim();
      const lower = message.toLowerCase();
      if (lower.includes('recurring rule') && !/(deactivate|move|remove)/.test(lower)) return `${message}. Deactivate or move that recurring rule first.`;
      if ((lower.includes('active account') || lower.includes('at least one account')) && !/(keep|remain|at least one)/.test(lower)) return `${message}. Keep at least one active account.`;
      return message;
    }
    return 'Set the balance to zero first, then archive the account. Existing transactions are preserved.';
  }
  private accountError(error: unknown, operation: 'save' | 'restore'): string {
    const message = this.backendMessage(error);
    if (message) {
      const lower = message.toLowerCase();
      if ((lower.includes('already exists') || lower.includes('duplicate')) && lower.includes('account') && !/(rename|unique)/.test(lower)) return `${message}. Rename the conflicting active account, then retry.`;
      if (lower.includes('currency') && !/(ledger currency|settings)/.test(lower)) return `${message}. Use the ledger currency configured in Settings.`;
      return message;
    }
    return operation === 'restore'
      ? 'Could not restore account. Check the account name and ledger currency, then try again.'
      : 'Check the account name, balance, and ledger currency, then try again.';
  }
  private backendMessage(error: unknown): string {
    const payload = (error as { error?: { detail?: unknown; message?: unknown } } | null)?.error;
    const message = payload?.detail ?? payload?.message;
    return typeof message === 'string' ? message.trim() : '';
  }
}
