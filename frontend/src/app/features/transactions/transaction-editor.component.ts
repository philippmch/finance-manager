import { CommonModule } from '@angular/common';
import { Component, OnInit } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ActivatedRoute, Router, RouterModule } from '@angular/router';
import { forkJoin, of } from 'rxjs';
import { catchError } from 'rxjs/operators';
import { Account, Category, TransactionRecord, TransactionStatus, TransactionType } from '../../models/finance.model';
import { AccountService } from '../../services/account.service';
import { CategoryService } from '../../services/category.service';
import { NotificationService } from '../../services/notification.service';
import { TransactionService } from '../../services/transaction.service';
import { SettingsService } from '../../services/settings.service';

@Component({
  selector: 'app-transaction-editor',
  standalone: true,
  imports: [CommonModule, ReactiveFormsModule, RouterModule],
  templateUrl: './transaction-editor.component.html',
  styleUrls: ['./transaction-editor.component.scss']
})
export class TransactionEditorComponent implements OnInit {
  readonly types: TransactionType[] = ['EXPENSE', 'INCOME'];
  readonly statuses: TransactionStatus[] = ['CLEARED', 'PENDING', 'RECONCILED'];
  accounts: Account[] = [];
  categories: Category[] = [];
  loading = false;
  saving = false;
  error = '';
  editingId: number | null = null;
  readonly form = this.fb.group({
    type: this.fb.nonNullable.control<TransactionType>('EXPENSE', Validators.required),
    amount: this.fb.nonNullable.control('', [Validators.required, Validators.min(0.01), Validators.pattern(/^\d+(?:\.\d{1,2})?$/)]),
    date: this.fb.nonNullable.control(this.defaultDate(), Validators.required),
    description: this.fb.nonNullable.control('', [Validators.required, Validators.maxLength(200)]),
    payee: this.fb.nonNullable.control('', Validators.maxLength(160)),
    accountId: this.fb.control<number | null>(null, Validators.required),
    categoryId: this.fb.control<number | null>(null, Validators.required),
    status: this.fb.nonNullable.control<TransactionStatus>('CLEARED', Validators.required),
    tags: this.fb.nonNullable.control('', Validators.maxLength(300)),
    notes: this.fb.nonNullable.control('', Validators.maxLength(2000))
  });

  constructor(
    private readonly fb: FormBuilder,
    private readonly transactionService: TransactionService,
    private readonly accountService: AccountService,
    private readonly categoryService: CategoryService,
    private readonly route: ActivatedRoute,
    private readonly router: Router,
    private readonly notifications: NotificationService,
    private readonly settings: SettingsService
  ) {}

  ngOnInit(): void {
    forkJoin({ accounts: this.accountService.list().pipe(catchError(() => of([]))), categories: this.categoryService.list().pipe(catchError(() => of([]))) }).subscribe(({ accounts, categories }) => { this.accounts = accounts.filter(account => account.archived !== true); this.categories = categories; });
    const id = Number(this.route.snapshot.paramMap.get('id'));
    if (Number.isFinite(id) && id > 0) { this.editingId = id; this.load(id); }
  }

  get title(): string { return this.editingId ? 'Edit transaction' : 'Add transaction'; }
  settingsCurrency(): string { return this.settings.currencyCode(); }
  visibleCategories(): Category[] { const type = this.form.controls.type.value; return this.categories.filter(category => category.archived !== true && (category.type === 'BOTH' || category.type === type)); }
  onTypeChange(): void {
    const selected = this.form.controls.categoryId.value;
    if (selected !== null && !this.visibleCategories().some(category => category.id === selected)) this.form.controls.categoryId.setValue(null);
  }
  submit(): void {
    if (this.form.invalid) { this.form.markAllAsTouched(); this.error = 'Complete the highlighted fields before saving.'; return; }
    const value = this.form.getRawValue();
    const record: TransactionRecord = { id: this.editingId ?? undefined, type: value.type, amount: Number(value.amount), date: value.date.length === 16 ? `${value.date}:00` : value.date, description: value.description.trim(), payee: value.payee.trim() || undefined, accountId: value.accountId ?? undefined, categoryId: value.categoryId ?? undefined, status: value.status, tags: value.tags.split(',').map(tag => tag.trim()).filter(Boolean).join(','), notes: value.notes.trim() || undefined };
    this.saving = true; this.error = '';
    const request = this.editingId ? this.transactionService.updateRecord(record) : this.transactionService.createRecord(record);
    request.subscribe({ next: () => { this.saving = false; this.notifications.success(this.editingId ? 'Transaction updated' : 'Transaction added'); void this.router.navigate(['/transactions']); }, error: () => { this.saving = false; this.error = 'The transaction could not be saved. Check the values and try again.'; } });
  }
  invalid(name: keyof typeof this.form.controls): boolean { const control = this.form.controls[name]; return control.invalid && (control.touched || control.dirty); }
  load(id: number): void {
    this.loading = true;
    this.transactionService.getRecordById(id).subscribe({
      next: record => {
        if (record.transferGroupId !== undefined && record.transferGroupId !== null && String(record.transferGroupId).trim() !== '') {
          this.loading = false;
          this.error = 'Transfers are managed as a group. Return to Transactions to delete or restore both legs together.';
          return;
        }
        this.form.patchValue({ type: record.type as TransactionType, amount: String(record.amount), date: this.asInputDate(record.date), description: record.description, payee: record.payee || '', accountId: record.accountId ?? null, categoryId: record.categoryId ?? null, status: (record.status as TransactionStatus) || 'CLEARED', tags: Array.isArray(record.tags) ? record.tags.join(', ') : record.tags || '', notes: record.notes || '' });
        this.loading = false;
      },
      error: () => { this.loading = false; this.error = 'This transaction could not be loaded.'; }
    });
  }
  private defaultDate(): string { const date = new Date(); return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}-${String(date.getDate()).padStart(2, '0')}T${String(date.getHours()).padStart(2, '0')}:${String(date.getMinutes()).padStart(2, '0')}`; }
  private asInputDate(value: string): string { return value ? value.slice(0, 16) : this.defaultDate(); }
}
