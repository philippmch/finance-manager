import { of } from 'rxjs';
import { ReportsOverview } from '../../models/finance.model';
import { AccountService } from '../../services/account.service';
import { BudgetService } from '../../services/budget.service';
import { RecurringService } from '../../services/recurring.service';
import { ReportService } from '../../services/report.service';
import { SettingsService } from '../../services/settings.service';
import { TransactionService } from '../../services/transaction.service';
import { OverviewComponent } from './overview.component';

describe('OverviewComponent chart scaling', () => {
  let component: OverviewComponent;
  let overviewLocale: string;

  beforeEach(() => {
    overviewLocale = 'en-IE';
    component = new OverviewComponent(
      { overview: () => of({} as ReportsOverview) } as unknown as ReportService,
      { list: () => of([]) } as unknown as AccountService,
      { progress: () => of([]) } as unknown as BudgetService,
      { list: () => of([]) } as unknown as RecurringService,
      { query: () => of({ items: [], total: 0, page: 0, size: 5, totalPages: 0 }) } as unknown as TransactionService,
      { currencyCode: () => 'EUR', settings: () => ({ locale: overviewLocale }), load: () => of({}) } as unknown as SettingsService
    );
  });

  it('uses one global maximum when months have unequal magnitudes', () => {
    component.report = {
      from: '2025-01-01', to: '2025-02-28', income: 110, expenses: 55, netCashFlow: 55,
      trend: [
        { label: 'Jan', income: 10, expenses: 5 },
        { label: 'Feb', income: 100, expenses: 50 }
      ]
    };

    expect(component.maxTrend).toBe(100);
    expect(component.trendHeight(10)).toBe(10);
    expect(component.trendHeight(50)).toBe(50);
    expect(component.trendHeight(100)).toBe(100);
    expect(component.trend[0].height).toBe(10);
    expect(component.trend[1].height).toBe(100);
  });

  it('formats dates and month labels with an underscore locale', () => {
    overviewLocale = 'en_IE';
    expect(() => component.formatDate('2025-07-01')).not.toThrow();
    expect(component.formatDate('2025-07-01')).toBe(new Intl.DateTimeFormat('en-IE', { month: 'short', day: 'numeric' }).format(new Date(2025, 6, 1)));
    component.period = '2025-07';
    expect(component.periodLabel()).toBe(new Intl.DateTimeFormat('en-IE', { month: 'long', year: 'numeric' }).format(new Date(2025, 6, 1)));
  });

  it('falls back when the saved locale is malformed', () => {
    overviewLocale = 'not a locale';
    expect(() => component.formatDate('2025-07-01')).not.toThrow();
    expect(component.formatDate('2025-07-01')).toBe(new Intl.DateTimeFormat('en-US', { month: 'short', day: 'numeric' }).format(new Date(2025, 6, 1)));
    component.period = '2025-07';
    expect(component.periodLabel()).toBe(new Intl.DateTimeFormat('en-US', { month: 'long', year: 'numeric' }).format(new Date(2025, 6, 1)));
  });
});
