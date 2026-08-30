import { routes } from '../app-routing.module';

describe('frontend routing contracts', () => {
  it('keeps every workspace feature on a lazy route with legacy aliases', () => {
    const routeByPath = new Map(routes.map(route => [route.path, route]));
    for (const path of ['dashboard', 'transactions', 'accounts', 'categories', 'planning', 'recurring', 'reports', 'settings']) {
      expect(routeByPath.get(path)?.loadComponent).toEqual(jasmine.any(Function), `route ${path} should lazy load`);
    }
    expect(routeByPath.get('add-transaction')?.redirectTo).toBe('transactions/new');
    expect(routeByPath.get('edit-transaction/:id')?.redirectTo).toBe('transactions/:id/edit');
    expect(routeByPath.get('budgets')?.redirectTo).toBe('planning');
    expect(routeByPath.get('data')?.redirectTo).toBe('settings');
  });
});
