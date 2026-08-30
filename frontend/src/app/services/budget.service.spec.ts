import { HttpClientTestingModule, HttpTestingController } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { BudgetService } from './budget.service';

describe('BudgetService', () => {
  let service: BudgetService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ imports: [HttpClientTestingModule], providers: [BudgetService] });
    service = TestBed.inject(BudgetService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('sends the supported budget shape, including rollover and no custom name', () => {
    service.create({ name: 'Ignored display name', categoryId: 4, amount: 250, period: '2025-01', rollover: true }).subscribe();
    const request = http.expectOne('/api/budgets');
    expect(request.request.body).toEqual({ categoryId: 4, period: '2025-01', amount: 250, rollover: true });
    request.flush({ id: 1, categoryId: 4, amount: 250, period: '2025-01', rollover: true });
  });

  it('serialises the progress period query', () => {
    service.progress('2025-01').subscribe();
    const request = http.expectOne(item => item.url === '/api/budgets/progress');
    expect(request.request.params.get('period')).toBe('2025-01');
    request.flush([]);
  });
});
