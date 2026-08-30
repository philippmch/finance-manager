import { CommonModule } from '@angular/common';
import { Component, OnInit } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterModule } from '@angular/router';
import { Category, CategoryType } from '../../models/finance.model';
import { CategoryService } from '../../services/category.service';
import { NotificationService } from '../../services/notification.service';
import { FilterTypePipe } from '../../pipes/filter-type.pipe';
import { AccessibleModalDirective } from '../../shared/accessible-modal.directive';

@Component({ selector: 'app-categories-page', standalone: true, imports: [CommonModule, ReactiveFormsModule, RouterModule, FilterTypePipe, AccessibleModalDirective], templateUrl: './categories-page.component.html', styleUrls: ['./categories-page.component.scss'] })
export class CategoriesPageComponent implements OnInit {
  categories: Category[] = [];
  loading = true;
  error = '';
  editorOpen = false;
  editing: Category | null = null;
  pendingArchive: Category | null = null;
  pendingRestore: Category | null = null;
  readonly types: CategoryType[] = ['EXPENSE', 'INCOME', 'BOTH'];
  readonly form = this.fb.group({ name: ['', [Validators.required, Validators.maxLength(80)]], type: this.fb.nonNullable.control<CategoryType>('EXPENSE', Validators.required), color: this.fb.nonNullable.control('#3176b8'), icon: this.fb.nonNullable.control('') });

  constructor(private readonly fb: FormBuilder, private readonly service: CategoryService, private readonly notifications: NotificationService) {}
  ngOnInit(): void { this.load(); }
  load(): void { this.loading = true; this.service.list(true).subscribe({ next: categories => { this.categories = categories; this.loading = false; this.error = ''; }, error: () => { this.loading = false; this.error = 'Categories are unavailable. Try again.'; } }); }
  openNew(): void { this.editing = null; this.form.reset({ name: '', type: 'EXPENSE', color: '#3176b8', icon: '' }); this.editorOpen = true; }
  openEdit(category: Category): void { if (category.archived) return; this.editing = category; this.form.reset({ name: category.name, type: category.type as CategoryType, color: category.color || '#3176b8', icon: category.icon || '' }); this.editorOpen = true; }
  save(): void { if (this.form.invalid) { this.form.markAllAsTouched(); return; } const value = this.form.getRawValue(); const category: Category = { id: this.editing?.id, name: String(value.name || '').trim(), type: value.type, color: value.color, icon: String(value.icon || '').trim() || undefined, archived: this.editing?.archived }; const request = this.editing ? this.service.update(category) : this.service.create(category); request.subscribe({ next: () => { this.editorOpen = false; this.notifications.success(this.editing ? 'Category updated' : 'Category created'); this.load(); }, error: () => this.notifications.error('Could not save category', 'Check the values and try again.') }); }
  askArchive(category: Category): void { if (!category.archived) this.pendingArchive = category; }
  archive(): void { const category = this.pendingArchive; if (!category?.id) return; this.service.archive(category.id).subscribe({ next: () => { this.pendingArchive = null; this.notifications.success('Category archived'); this.load(); }, error: () => this.notifications.error('Could not archive category') }); }
  askRestore(category: Category): void { if (category.archived) this.pendingRestore = category; }
  restore(): void { const category = this.pendingRestore; if (!category?.id) return; this.service.restore(category.id).subscribe({ next: () => { this.pendingRestore = null; this.notifications.success('Category restored'); this.load(); }, error: () => this.notifications.error('Could not restore category') }); }
  invalid(name: keyof typeof this.form.controls): boolean { const control = this.form.controls[name]; return control.invalid && (control.touched || control.dirty); }
}
