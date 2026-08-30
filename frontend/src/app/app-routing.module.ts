import { NgModule } from '@angular/core';
import { RouterModule, Routes } from '@angular/router';

export const routes: Routes = [
  { path: '', redirectTo: 'dashboard', pathMatch: 'full' },
  { path: 'dashboard', loadComponent: () => import('./features/overview/overview.component').then(module => module.OverviewComponent) },
  { path: 'transactions/new', loadComponent: () => import('./features/transactions/transaction-editor.component').then(module => module.TransactionEditorComponent) },
  { path: 'transactions/:id/edit', loadComponent: () => import('./features/transactions/transaction-editor.component').then(module => module.TransactionEditorComponent) },
  { path: 'transactions', loadComponent: () => import('./features/transactions/transactions-page.component').then(module => module.TransactionsPageComponent) },
  { path: 'add-transaction', redirectTo: 'transactions/new', pathMatch: 'full' },
  { path: 'edit-transaction/:id', redirectTo: 'transactions/:id/edit', pathMatch: 'full' },
  { path: 'accounts', loadComponent: () => import('./features/accounts/accounts-page.component').then(module => module.AccountsPageComponent) },
  { path: 'categories', loadComponent: () => import('./features/categories/categories-page.component').then(module => module.CategoriesPageComponent) },
  { path: 'planning', loadComponent: () => import('./features/planning/planning-page.component').then(module => module.PlanningPageComponent) },
  { path: 'budgets', redirectTo: 'planning', pathMatch: 'full' },
  { path: 'goals', redirectTo: 'planning', pathMatch: 'full' },
  { path: 'recurring', loadComponent: () => import('./features/recurring/recurring-page.component').then(module => module.RecurringPageComponent) },
  { path: 'reports', loadComponent: () => import('./features/reports/reports-page.component').then(module => module.ReportsPageComponent) },
  { path: 'settings', loadComponent: () => import('./features/settings/settings-page.component').then(module => module.SettingsPageComponent) },
  { path: 'data', redirectTo: 'settings', pathMatch: 'full' },
  { path: '**', redirectTo: 'dashboard' }
];

@NgModule({ imports: [RouterModule.forRoot(routes)], exports: [RouterModule] })
export class AppRoutingModule {}
