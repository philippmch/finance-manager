import { of, throwError } from 'rxjs';
import { TransactionType } from '../../models/transaction.model';
import { TransactionService } from '../../services/transaction.service';
import { DashboardComponent } from './dashboard.component';

describe('DashboardComponent', () => {
  it('reports a period request failure while preserving the other period results', () => {
    let requestCount = 0;
    const service = {
      getTransactionsBetweenDates: jasmine.createSpy().and.callFake(() => {
        requestCount += 1;
        if (requestCount === 2) {
          return throwError(() => new Error('offline'));
        }

        return of([{
          description: 'Lunch',
          amount: 12.345,
          date: '2025-01-13T12:00:00',
          category: 'Food',
          type: TransactionType.EXPENSE
        }]);
      })
    } as unknown as TransactionService;
    const component = new DashboardComponent(service);

    component.loadPeriodExpenses();

    expect(component.periodLoading).toBeFalse();
    expect(component.periodError).toContain('could not be loaded');
    expect(component.dailyExpenses).toBe(12.35);
    expect(component.weeklyExpenses).toBeNull();
  });

  it('marks a failed financial summary as unavailable instead of showing zeroes as data', () => {
    spyOn(console, 'error');
    const service = {
      getFinancialSummary: jasmine.createSpy().and.returnValue(throwError(() => new Error('offline')))
    } as unknown as TransactionService;
    const component = new DashboardComponent(service);

    component.loadFinancialSummary();

    expect(component.summaryLoading).toBeFalse();
    expect(component.summaryError).toContain('unavailable');
  });
});
