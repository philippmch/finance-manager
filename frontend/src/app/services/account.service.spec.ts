import { HttpClientTestingModule, HttpTestingController } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { AccountService } from './account.service';

describe('AccountService', () => {
  let service: AccountService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [HttpClientTestingModule],
      providers: [AccountService]
    });
    service = TestBed.inject(AccountService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('keeps computed balance fields out of account write requests', () => {
    service.update({
      id: 7,
      name: 'Main account',
      type: 'CHECKING',
      currency: 'EUR',
      openingBalance: 100,
      currentBalance: 125,
      archived: false
    }).subscribe();

    const request = http.expectOne('/api/accounts/7');
    expect(request.request.body).toEqual({
      name: 'Main account',
      type: 'CHECKING',
      currency: 'EUR',
      openingBalance: 100,
      color: undefined
    });
    request.flush({ id: 7, name: 'Main account', type: 'CHECKING', currency: 'EUR', openingBalance: 100, currentBalance: 125, archived: false });
  });
});
