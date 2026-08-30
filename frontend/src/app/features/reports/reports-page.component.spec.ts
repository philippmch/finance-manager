import { ReportsOverview, ReportSeriesPoint } from '../../models/finance.model';
import { NotificationService } from '../../services/notification.service';
import { ReportService } from '../../services/report.service';
import { SettingsService } from '../../services/settings.service';
import { ReportsPageComponent } from './reports-page.component';

describe('ReportsPageComponent cash-flow chart mapping', () => {
  let component: ReportsPageComponent;

  beforeEach(() => {
    component = new ReportsPageComponent(
      {} as ReportService,
      {} as NotificationService,
      {} as SettingsService
    );
  });

  it('uses a symmetric shared net domain and maps positive, zero, and negative values around y=75', () => {
    const points: ReportSeriesPoint[] = [
      { label: 'Positive', income: 150, expenses: 50, net: 100 },
      { label: 'Zero', income: 50, expenses: 50, net: 0 },
      { label: 'Negative', income: 20, expenses: 120, net: -100 }
    ];
    component.report = { from: '2025-01-01', to: '2025-03-31', income: 220, expenses: 220, netCashFlow: 0, trend: points } as ReportsOverview;

    expect(component.maxAbsNet).toBe(100);
    expect(component.trendY(points[0])).toBe(20);
    expect(component.trendY(points[1])).toBe(75);
    expect(component.trendY(points[2])).toBe(130);
    expect(component.trendPoints).toBe('0,20 260,75 520,130');
  });

  it('centres a single trend point for both the polyline and circle', () => {
    const point: ReportSeriesPoint = { label: 'Only month', income: 50, expenses: 50, net: 0 };
    component.report = { from: '2025-01-01', to: '2025-01-31', income: 50, expenses: 50, netCashFlow: 0, trend: [point] } as ReportsOverview;

    expect(component.trendPoints).toBe('260,75');
    expect(component.trendY(point)).toBe(75);
  });
});
