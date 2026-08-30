import { TransactionType } from '../../models/transaction.model';
import { TransactionService } from '../../services/transaction.service';
import { TransactionListComponent } from './transaction-list.component';

describe('TransactionListComponent', () => {
  let component: TransactionListComponent;

  beforeEach(() => {
    component = new TransactionListComponent({} as TransactionService);
    component.transactions = [
      {
        id: 1,
        description: 'Coffee',
        amount: 12.3,
        date: '2025-01-15T14:30:00',
        category: 'Food & Dining',
        type: TransactionType.EXPENSE
      },
      {
        id: 2,
        description: 'Salary',
        amount: 1200,
        date: '2025-01-10T09:00:00',
        category: 'Salary',
        type: TransactionType.INCOME
      },
      {
        id: 3,
        description: 'Groceries',
        amount: 45.75,
        date: '2025-01-20T18:00:00',
        category: 'Food & Dining',
        type: TransactionType.EXPENSE
      }
    ];
  });

  it('filters by type and description/category text', () => {
    component.filterType = 'EXPENSE';
    component.searchTerm = 'food';
    component.applyFilters();

    expect(component.filteredTransactions.map(transaction => transaction.id)).toEqual([3, 1]);
  });

  it('matches the amount promised by the search field, including cents', () => {
    component.searchTerm = '12.30';
    component.applyFilters();

    expect(component.filteredTransactions.map(transaction => transaction.id)).toEqual([1]);
  });

  it('sorts by date and exposes the active sort to assistive technology', () => {
    component.sortField = 'date';
    component.sortDirection = 'asc';
    component.applyFilters();

    expect(component.filteredTransactions.map(transaction => transaction.id)).toEqual([2, 1, 3]);
    expect(component.getAriaSort('date')).toBe('ascending');
    expect(component.getAriaSort('amount')).toBe('none');
  });
});
