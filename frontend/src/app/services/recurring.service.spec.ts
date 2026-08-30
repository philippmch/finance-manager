import { HttpClientTestingModule, HttpTestingController } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { RecurringService } from './recurring.service';

describe('RecurringService', () => {
  let service: RecurringService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ imports: [HttpClientTestingModule], providers: [RecurringService] });
    service = TestBed.inject(RecurringService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('sends canonical recurring fields and manual process-through date', () => {
    service.create({ description: 'Rent', amount: 900, type: 'EXPENSE', accountId: 1, categoryId: 2, frequency: 'MONTHLY', nextDueDate: '2025-01-05', intervalValue: 1, autoPost: false, tags: 'home' }).subscribe();
    const create = http.expectOne('/api/recurring');
    expect(create.request.body.nextDueDate).toBe('2025-01-05');
    expect(create.request.body.intervalValue).toBe(1);
    expect(create.request.body.autoPost).toBeFalse();
    create.flush({ id: 1 });

    service.process('2025-01-31').subscribe();
    const process = http.expectOne(request => request.url === '/api/recurring/process');
    expect(process.request.params.get('through')).toBe('2025-01-31');
    process.flush([]);
  });
});
