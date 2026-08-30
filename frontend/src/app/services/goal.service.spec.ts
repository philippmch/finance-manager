import { HttpClientTestingModule, HttpTestingController } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { GoalService } from './goal.service';

describe('GoalService', () => {
  let service: GoalService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ imports: [HttpClientTestingModule], providers: [GoalService] });
    service = TestBed.inject(GoalService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('keeps notes and accountId in create/update payloads', () => {
    service.create({ name: 'Emergency fund', targetAmount: 1000, currentAmount: 100, accountId: 3, notes: 'Six months of expenses' }).subscribe();
    const create = http.expectOne('/api/goals');
    expect(create.request.body).toEqual({ name: 'Emergency fund', targetAmount: 1000, currentAmount: 100, targetDate: undefined, accountId: 3, color: undefined, notes: 'Six months of expenses' });
    create.flush({ id: 4 });

    service.update({ id: 4, name: 'Emergency fund', targetAmount: 1200, currentAmount: 200, accountId: 3, notes: 'Updated' }).subscribe();
    const update = http.expectOne('/api/goals/4');
    expect(update.request.body.notes).toBe('Updated');
    update.flush({ id: 4 });
  });

  it('uses includeArchived and the dedicated restore endpoint', () => {
    service.list(true).subscribe();
    const list = http.expectOne(request => request.url === '/api/goals');
    expect(list.request.params.get('includeArchived')).toBe('true');
    list.flush([]);
    service.restore(4).subscribe();
    http.expectOne('/api/goals/4/restore').flush({ id: 4 });
  });
});
