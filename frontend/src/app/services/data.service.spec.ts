import { HttpClientTestingModule, HttpTestingController } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { DataService } from './data.service';

describe('DataService', () => {
  let service: DataService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ imports: [HttpClientTestingModule], providers: [DataService] });
    service = TestBed.inject(DataService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('uploads a parsed backup object rather than a file blob', () => {
    const backup = {
      format: 'finance-manager-backup' as const, version: 1 as const,
      accounts: [], categories: [], transactions: [], budgets: [], recurringRules: [], savingsGoals: [],
      settings: { currency: 'EUR', locale: 'en-IE', firstDayOfWeek: 1, theme: 'SYSTEM' }
    };
    service.restoreJson(backup).subscribe();
    const request = http.expectOne('/api/data/restore');
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual(backup);
    request.flush({});
  });
});
