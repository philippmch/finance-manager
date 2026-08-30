import { CommonModule } from '@angular/common';
import { Component, OnInit } from '@angular/core';
import { FormBuilder, FormsModule, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterModule } from '@angular/router';
import { Account, Category, RecurrenceFrequency, RecurringRule } from '../../models/finance.model';
import { AccountService } from '../../services/account.service';
import { CategoryService } from '../../services/category.service';
import { NotificationService } from '../../services/notification.service';
import { RecurringService } from '../../services/recurring.service';
import { MoneyPipe } from '../../pipes/money.pipe';
import { LocalDatePipe } from '../../pipes/local-date.pipe';
import { AccessibleModalDirective } from '../../shared/accessible-modal.directive';

@Component({ selector: 'app-recurring-page', standalone: true, imports: [CommonModule, FormsModule, ReactiveFormsModule, RouterModule, MoneyPipe, LocalDatePipe, AccessibleModalDirective], templateUrl: './recurring-page.component.html', styleUrls: ['./recurring-page.component.scss'] })
export class RecurringPageComponent implements OnInit {
  rules: RecurringRule[] = [];
  accounts: Account[] = [];
  categories: Category[] = [];
  loading = true;
  error = '';
  processing = false;
  editorOpen = false;
  editing: RecurringRule | null = null;
  pendingRemove: RecurringRule | null = null;
  readonly frequencies: RecurrenceFrequency[] = ['DAILY', 'WEEKLY', 'MONTHLY', 'YEARLY'];
  readonly form = this.fb.group({ description: ['', [Validators.required, Validators.maxLength(200)]], amount: this.fb.nonNullable.control('', [Validators.required, Validators.min(0.01)]), type: this.fb.nonNullable.control<'INCOME' | 'EXPENSE'>('EXPENSE', Validators.required), accountId: this.fb.control<number | null>(null, Validators.required), categoryId: this.fb.control<number | null>(null), frequency: this.fb.nonNullable.control<RecurrenceFrequency>('MONTHLY', Validators.required), intervalValue: this.fb.nonNullable.control(1, [Validators.required, Validators.min(1), Validators.max(99)]), nextDueDate: this.fb.nonNullable.control(this.today(), Validators.required), endDate: this.fb.nonNullable.control(''), autoPost: this.fb.nonNullable.control(false), payee: this.fb.nonNullable.control(''), tags: this.fb.nonNullable.control(''), notes: this.fb.nonNullable.control('') });

  constructor(private readonly fb: FormBuilder, private readonly service: RecurringService, private readonly accountService: AccountService, private readonly categoryService: CategoryService, private readonly notifications: NotificationService) {}

  ngOnInit(): void { this.load(); this.accountService.list().subscribe({ next: accounts => this.accounts = accounts, error: () => undefined }); this.categoryService.list().subscribe({ next: categories => this.categories = categories, error: () => undefined }); }
  load(): void { this.loading = true; this.service.list().subscribe({ next: rules => { this.rules = [...rules].sort((a, b) => this.dueDate(a).localeCompare(this.dueDate(b))); this.loading = false; this.error = ''; }, error: () => { this.loading = false; this.error = 'Recurring entries are unavailable. Try again.'; } }); }
  get due(): RecurringRule[] { return this.rules.filter(rule => rule.active !== false && this.dueDate(rule) <= this.today()); }
  get upcoming(): RecurringRule[] { return this.rules.filter(rule => rule.active !== false && this.dueDate(rule) > this.today()); }
  openNew(): void { this.editing = null; this.form.reset({ description: '', amount: '', type: 'EXPENSE', accountId: null, categoryId: null, frequency: 'MONTHLY', intervalValue: 1, nextDueDate: this.today(), endDate: '', autoPost: false, payee: '', tags: '', notes: '' }); this.editorOpen = true; }
  openEdit(rule: RecurringRule): void { this.editing = rule; this.form.reset({ description: rule.description, amount: String(rule.amount), type: rule.type as 'INCOME' | 'EXPENSE', accountId: rule.accountId ?? null, categoryId: rule.categoryId ?? null, frequency: rule.frequency as RecurrenceFrequency, intervalValue: rule.intervalValue || 1, nextDueDate: this.dueDate(rule), endDate: rule.endDate || '', autoPost: rule.autoPost ?? false, payee: rule.payee || '', tags: Array.isArray(rule.tags) ? rule.tags.join(', ') : rule.tags || '', notes: rule.notes || '' }); this.onTypeChange(); this.editorOpen = true; }
  visibleCategories(): Category[] { const type = this.form.controls.type.value; return this.categories.filter(category => category.archived !== true && (category.type === 'BOTH' || category.type === type)); }
  onTypeChange(): void { const selected = this.form.controls.categoryId.value; if (selected !== null && !this.visibleCategories().some(category => category.id === selected)) this.form.controls.categoryId.setValue(null); }
  save(): void { if (this.form.invalid) { this.form.markAllAsTouched(); return; } const value = this.form.getRawValue(); const rule: RecurringRule = { id: this.editing?.id, description: String(value.description || '').trim(), amount: Number(value.amount), type: value.type, accountId: value.accountId ?? undefined, categoryId: value.categoryId ?? undefined, frequency: value.frequency, intervalValue: Number(value.intervalValue), nextDueDate: value.nextDueDate, endDate: value.endDate || undefined, autoPost: value.autoPost, payee: String(value.payee || '').trim() || undefined, tags: String(value.tags || '').split(',').map(tag => tag.trim()).filter(Boolean).join(','), notes: String(value.notes || '').trim() || undefined, active: this.editing?.active ?? true }; const request = this.editing ? this.service.update(rule) : this.service.create(rule); request.subscribe({ next: () => { this.editorOpen = false; this.notifications.success(this.editing ? 'Recurring entry updated' : 'Recurring entry created'); this.load(); }, error: () => this.notifications.error('Could not save recurring entry') }); }
  askRemove(rule: RecurringRule): void { this.pendingRemove = rule; }
  remove(): void { const rule = this.pendingRemove; if (!rule?.id) return; const snapshot: RecurringRule = { ...rule, id: undefined }; this.service.remove(rule.id).subscribe({ next: () => { this.pendingRemove = null; this.notifications.show('info', 'Recurring entry removed', 'You can undo this removal while this notice is visible.', { label: 'Undo', run: () => this.undoRemove(snapshot) }); this.load(); }, error: () => this.notifications.error('Could not remove recurring entry') }); }
  private undoRemove(snapshot: RecurringRule): void { this.service.create(snapshot).subscribe({ next: () => { this.notifications.success('Recurring entry restored'); this.load(); }, error: () => this.notifications.error('Could not restore recurring entry') }); }
  processThroughToday(): void { if (this.processing) return; this.processing = true; this.service.process(this.today()).subscribe({ next: result => { this.processing = false; const count = Array.isArray(result) ? result.length : 0; this.notifications.info(count ? `${count} recurring entr${count === 1 ? 'y' : 'ies'} posted` : 'Everything is already up to date', count ? 'Entries were generated as CLEARED or PENDING according to each rule.' : 'No duplicate entries were created.'); this.load(); }, error: () => { this.processing = false; this.notifications.error('Could not process recurring entries'); } }); }
  dueDate(rule: RecurringRule): string { return rule.nextDueDate || rule.nextDate || ''; }
  accountName(id?: number): string { return this.accounts.find(account => account.id === id)?.name || 'Unassigned'; }
  private today(): string { const date = new Date(); return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}-${String(date.getDate()).padStart(2, '0')}`; }
}
