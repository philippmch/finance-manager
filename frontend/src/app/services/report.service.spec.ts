import { HttpClientTestingModule, HttpTestingController } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ReportService } from './report.service';

describe('ReportService', () => {
  let service: ReportService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ imports: [HttpClientTestingModule], providers: [ReportService] });
    service = TestBed.inject(ReportService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('maps backend report aliases into the stable view model', () => {
    service.overview('2025-01-01', '2025-01-31').subscribe(report => {
      expect(report.trend?.[0].label).toBe('2025-01');
      expect(report.categories?.[0]).toEqual(jasmine.objectContaining({ categoryId: 4, label: 'Food', amount: 30 }));
      expect(report.accounts?.[0]).toEqual(jasmine.objectContaining({ accountId: 2, label: 'Checking', amount: 100 }));
      expect(report.accounts?.[0]?.currency).toBe('EUR');
      expect(report.accounts?.[0]?.percentage).toBe(66.67);
      expect(report.accounts?.[1]?.percentage).toBe(33.33);
    });

    const request = http.expectOne(req => req.url === '/api/reports/overview');
    expect(request.request.params.get('from')).toBe('2025-01-01');
    expect(request.request.params.get('to')).toBe('2025-01-31');
    request.flush({
      from: '2025-01-01',
      to: '2025-01-31',
      income: 100,
      expenses: 30,
      netCashFlow: 70,
      monthlyTrend: [{ label: '2025-01', income: 100, expenses: 30, net: 70 }],
      spendingByCategory: [{ categoryId: 4, name: 'Food', amount: 30 }],
      accountBalances: [{ accountId: 2, name: 'Checking', balance: 100, currency: 'EUR' }, { accountId: 3, name: 'Savings', balance: 50, currency: 'EUR' }]
    });
  });
});
