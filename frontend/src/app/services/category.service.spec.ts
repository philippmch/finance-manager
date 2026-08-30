import { HttpClientTestingModule, HttpTestingController } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { CategoryService } from './category.service';

describe('CategoryService', () => {
  let service: CategoryService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ imports: [HttpClientTestingModule], providers: [CategoryService] });
    service = TestBed.inject(CategoryService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('loads archived records and restores through the dedicated endpoint', () => {
    service.list(true).subscribe();
    const list = http.expectOne(request => request.url === '/api/categories');
    expect(list.request.params.get('includeArchived')).toBe('true');
    list.flush([]);
    service.restore(6).subscribe();
    http.expectOne('/api/categories/6/restore').flush({ id: 6 });
  });
});
