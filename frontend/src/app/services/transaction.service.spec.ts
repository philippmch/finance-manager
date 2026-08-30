import { HttpClientTestingModule, HttpTestingController } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { TransactionService } from './transaction.service';

describe('TransactionService', () => {
  let service: TransactionService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [HttpClientTestingModule],
      providers: [TransactionService]
    });
    service = TestBed.inject(TransactionService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('uses the relative API path and sends timezone-free LocalDateTime parameters', () => {
    service.getTransactionsBetweenDates('2025-01-06T00:00', '2025-01-12T23:59').subscribe();

    const request = http.expectOne(req => req.url === '/api/transactions/date-range');
    expect(request.request.params.get('startDate')).toBe('2025-01-06T00:00:00');
    expect(request.request.params.get('endDate')).toBe('2025-01-12T23:59:00');
    expect(request.request.url).not.toContain('localhost:8080');
    request.flush([]);
  });

  it('encodes description search as query parameters', () => {
    service.getTransactionsByDescription('coffee & cake').subscribe();

    const request = http.expectOne(req => req.url === '/api/transactions/search');
    expect(request.request.params.get('description')).toBe('coffee & cake');
    request.flush([]);
  });
});
