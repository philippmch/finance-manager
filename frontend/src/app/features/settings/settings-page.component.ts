import { CommonModule } from '@angular/common';
import { Component, OnInit } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { finalize, switchMap, tap } from 'rxjs/operators';
import { AppSettings, BackupDocument, BackupSummary, ImportPreview, TransactionRecord } from '../../models/finance.model';
import { DataService } from '../../services/data.service';
import { NotificationService } from '../../services/notification.service';
import { SettingsService } from '../../services/settings.service';
import { AccessibleModalDirective } from '../../shared/accessible-modal.directive';

@Component({ selector: 'app-settings-page', standalone: true, imports: [CommonModule, ReactiveFormsModule, AccessibleModalDirective], templateUrl: './settings-page.component.html', styleUrls: ['./settings-page.component.scss'] })
export class SettingsPageComponent implements OnInit {
  readonly restoreWarning = 'Warning: replacement deletes/replaces all current local data.';
  saving = false;
  loading = true;
  error = '';
  backupLoading = false;
  restoreLoading = false;
  csvLoading = false;
  importLoading = false;
  importFile: File | null = null;
  importPreview: ImportPreview | null = null;
  restoreCandidate: BackupDocument | null = null;
  restoreSummary: BackupSummary | null = null;
  restoreDialog = false;
  restoreError = '';
  readonly form = this.fb.group({ currency: this.fb.nonNullable.control('EUR', [Validators.required, Validators.maxLength(3)]), locale: this.fb.nonNullable.control('en-IE', Validators.required), firstDayOfWeek: this.fb.nonNullable.control(1, [Validators.required, Validators.min(1), Validators.max(7)]), theme: this.fb.nonNullable.control<'SYSTEM' | 'LIGHT' | 'DARK'>('SYSTEM', Validators.required) });

  constructor(readonly settings: SettingsService, private readonly data: DataService, private readonly fb: FormBuilder, private readonly notifications: NotificationService) {}

  ngOnInit(): void {
    this.loadSettings();
  }

  retryLoad(): void {
    this.loadSettings();
  }

  save(): void {
    if (this.form.invalid) { this.form.markAllAsTouched(); return; }
    this.saving = true;
    this.settings.update(this.form.getRawValue()).subscribe({ next: () => { this.saving = false; this.notifications.success('Settings saved'); }, error: error => { this.saving = false; this.notifications.error('Could not save settings', this.settingsError(error)); } });
  }

  downloadJson(): void {
    this.backupLoading = true;
    this.data.exportJson().pipe(finalize(() => this.backupLoading = false)).subscribe({ next: blob => { this.download(blob, `ledger-backup-${this.today()}.json`); this.notifications.success('Backup downloaded'); }, error: () => this.notifications.error('Could not create a backup') });
  }

  selectRestore(event: Event): void {
    const file = (event.target as HTMLInputElement).files?.[0];
    if (!file) return;
    this.restoreCandidate = null;
    this.restoreSummary = null;
    this.restoreError = '';
    file.text().then(text => {
      try {
        const document = this.parseAndValidateBackup(text);
        this.restoreCandidate = document;
        this.restoreSummary = this.summariseBackup(document);
        this.restoreDialog = true;
      } catch (error) {
        this.restoreError = error instanceof Error ? error.message : 'The backup file could not be read.';
        this.notifications.error('Backup not accepted', this.restoreError);
      }
    }).catch(() => {
      this.restoreError = 'The backup file could not be read.';
      this.notifications.error('Backup not accepted', this.restoreError);
    });
  }

  cancelRestore(): void {
    this.restoreDialog = false;
    this.restoreCandidate = null;
    this.restoreSummary = null;
  }

  restoreJson(): void {
    const candidate = this.restoreCandidate;
    if (!candidate || this.restoreLoading) return;
    this.restoreLoading = true;
    let restoreCompleted = false;
    this.data.restoreJson(candidate).pipe(
      tap(() => { restoreCompleted = true; }),
      switchMap(() => this.settings.reload()),
      finalize(() => this.restoreLoading = false)
    ).subscribe({
      next: value => {
        this.form.reset(this.normalise(value));
        this.cancelRestore();
        this.notifications.success('Backup restored', 'Ledger data restored; currency, locale, week-start, and theme settings are active across the app.');
      },
      error: error => {
        if (restoreCompleted) {
          this.cancelRestore();
          this.notifications.warning('Backup restored; settings refresh failed', this.settingsRefreshFailure(error));
        } else {
          this.notifications.error('Restore stopped', this.restoreFailure(error));
        }
      }
    });
  }

  downloadCsv(): void {
    this.csvLoading = true;
    this.data.exportTransactionsCsv().pipe(finalize(() => this.csvLoading = false)).subscribe({ next: blob => { this.download(blob, `ledger-transactions-${this.today()}.csv`); this.notifications.success('CSV downloaded'); }, error: () => this.notifications.error('Could not export transactions') });
  }

  selectCsv(event: Event): void {
    const file = (event.target as HTMLInputElement).files?.[0];
    if (!file) return;
    this.importFile = file;
    this.importPreview = null;
    this.importLoading = true;
    this.data.importTransactionsCsv(file, true).pipe(finalize(() => this.importLoading = false)).subscribe({ next: result => { this.importPreview = this.normalisePreview(result); }, error: () => this.notifications.error('Could not preview CSV', 'Check the header and date/amount columns.') });
  }

  commitCsv(): void {
    if (!this.importFile || !this.importPreview || this.importPreview.invalid > 0) return;
    this.importLoading = true;
    this.data.importTransactionsCsv(this.importFile, false).pipe(finalize(() => this.importLoading = false)).subscribe({ next: result => { const summary = this.normalisePreview(result); this.importPreview = summary; this.notifications.success('CSV imported', `${summary.accepted ?? summary.valid} transaction${(summary.accepted ?? summary.valid) === 1 ? '' : 's'} added.`); }, error: () => this.notifications.error('Could not import CSV') });
  }

  previewRows(): TransactionRecord[] { return this.importPreview?.preview ?? this.importPreview?.rows ?? []; }

  parseAndValidateBackup(text: string): BackupDocument {
    if (!text.trim()) throw new Error('The backup file is empty.');
    let value: unknown;
    try { value = JSON.parse(text); } catch { throw new Error('The backup file is not valid JSON.'); }
    if (!value || typeof value !== 'object' || Array.isArray(value)) throw new Error('The backup must be a JSON object.');
    const document = value as Record<string, unknown>;
    if (document['format'] !== 'finance-manager-backup') throw new Error('Backup format is unsupported.');
    if (document['version'] !== 1) throw new Error('Backup version is unsupported.');
    for (const field of ['accounts', 'categories', 'transactions', 'budgets', 'recurringRules', 'savingsGoals']) {
      if (!Array.isArray(document[field])) throw new Error(`Backup field '${field}' must be an array.`);
    }
    const settings = document['settings'];
    if (!settings || typeof settings !== 'object' || Array.isArray(settings)) throw new Error('Backup settings must be an object.');
    return document as BackupDocument;
  }

  summariseBackup(value: BackupDocument): BackupSummary {
    return { accounts: value.accounts.length, categories: value.categories.length, transactions: value.transactions.length, budgets: value.budgets.length, recurringRules: value.recurringRules.length, savingsGoals: value.savingsGoals.length };
  }

  private normalise(value: AppSettings): { currency: string; locale: string; firstDayOfWeek: number; theme: 'SYSTEM' | 'LIGHT' | 'DARK' } { const theme = String(value.theme || 'SYSTEM').toUpperCase(); return { currency: value.currency || 'EUR', locale: value.locale || 'en-IE', firstDayOfWeek: Number(value.firstDayOfWeek || 1), theme: theme === 'LIGHT' || theme === 'DARK' ? theme : 'SYSTEM' }; }
  private loadSettings(): void {
    this.loading = true;
    this.error = '';
    this.settings.load().subscribe({
      next: value => { this.form.reset(this.normalise(value)); this.loading = false; },
      error: () => { this.loading = false; this.error = 'Settings are unavailable.'; }
    });
  }
  private normalisePreview(value: ImportPreview | TransactionRecord[]): ImportPreview { if (Array.isArray(value)) return { rows: value, preview: value, valid: value.length, invalid: 0, duplicates: 0, total: value.length, accepted: value.length, errors: [] }; return { rows: value.rows || value.preview || [], preview: value.preview || value.rows || [], valid: value.valid ?? value.accepted ?? 0, invalid: value.invalid ?? 0, duplicates: value.duplicates ?? 0, total: value.total, accepted: value.accepted, errors: value.errors || [] }; }
  private settingsError(error: unknown): string {
    const message = this.backendMessage(error);
    if (typeof message === 'string' && message.toLowerCase().includes('currenc')) {
      return `${message}. Currency can change only before monetary data exists.`;
    }
    return typeof message === 'string' && message.trim() ? message : 'Check the values and try again.';
  }
  private restoreFailure(error: unknown): string {
    const message = this.backendMessage(error);
    if (message) return `${message} The existing ledger was not replaced.`;
    return 'The server could not create its durable pre-restore snapshot, so the existing ledger was not replaced. Try again or check the local API.';
  }
  private settingsRefreshFailure(error: unknown): string {
    const message = this.backendMessage(error);
    return message
      ? `${message} The restored display settings are not active yet; reopen Settings or retry.`
      : 'Ledger data was restored, but display settings could not be refreshed. Reopen Settings or retry.';
  }
  private backendMessage(error: unknown): string {
    const payload = (error as { error?: { message?: unknown; detail?: unknown } } | null)?.error;
    const message = payload?.message ?? payload?.detail;
    if (typeof message === 'string') return message.trim();
    const direct = (error as { message?: unknown } | null)?.message;
    return typeof direct === 'string' ? direct.trim() : '';
  }
  private download(blob: Blob, name: string): void { const url = URL.createObjectURL(blob); const anchor = document.createElement('a'); anchor.href = url; anchor.download = name; anchor.click(); URL.revokeObjectURL(url); }
  private today(): string { const date = new Date(); return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}-${String(date.getDate()).padStart(2, '0')}`; }
}
