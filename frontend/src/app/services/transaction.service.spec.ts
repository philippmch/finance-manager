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

  it('serializes enhanced filters for the paged transaction query', () => {
    service.query({ q: 'rent', accountId: 4, categoryId: 8, status: 'PENDING', from: '2025-01-01', to: '2025-01-31', page: 2, size: 25, sort: 'amount', direction: 'asc', includeDeleted: false }).subscribe();

    const request = http.expectOne(req => req.url === '/api/transactions/query');
    expect(request.request.params.get('q')).toBe('rent');
    expect(request.request.params.get('accountId')).toBe('4');
    expect(request.request.params.get('page')).toBe('2');
    expect(request.request.params.get('size')).toBe('25');
    expect(request.request.params.get('includeDeleted')).toBe('false');
    expect(request.request.params.get('direction')).toBe('asc');
    request.flush({ items: [], total: 0, page: 2, size: 25, totalPages: 0 });
  });

  it('uses restore and transfer endpoints without coupling the UI to legacy URLs', () => {
    service.restore(12).subscribe();
    http.expectOne(req => req.url === '/api/transactions/12/restore').flush({ id: 12 });

    service.transfer({ fromAccountId: 1, toAccountId: 2, amount: 25, date: '2025-01-01' }).subscribe();
    const transfer = http.expectOne('/api/transfers');
    expect(transfer.request.body).toEqual({ fromAccountId: 1, toAccountId: 2, amount: 25, date: '2025-01-01' });
    transfer.flush([]);

    service.restoreTransfer('group/7').subscribe();
    const restoreTransfer = http.expectOne('/api/transfers/group%2F7/restore');
    expect(restoreTransfer.request.method).toBe('POST');
    restoreTransfer.flush([]);
  });
});
