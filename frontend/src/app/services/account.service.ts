import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Account } from '../models/finance.model';

@Injectable({ providedIn: 'root' })
export class AccountService {
  private readonly apiUrl = '/api/accounts';
  constructor(private readonly http: HttpClient) {}
  list(includeArchived = false) { return this.http.get<Account[]>(this.apiUrl, { params: { includeArchived } }); }
  get(id: number) { return this.http.get<Account>(`${this.apiUrl}/${id}`); }
  create(account: Account) { return this.http.post<Account>(this.apiUrl, this.payload(account)); }
  update(account: Account) { return this.http.put<Account>(`${this.apiUrl}/${account.id}`, this.payload(account)); }
  archive(id: number) { return this.http.delete<void>(`${this.apiUrl}/${id}`); }
  restore(id: number) { return this.http.post<Account>(`${this.apiUrl}/${id}/restore`, {}); }
  private payload(account: Account): Pick<Account, 'name' | 'type' | 'currency' | 'openingBalance' | 'color'> {
    return {
      name: account.name,
      type: account.type,
      currency: account.currency,
      openingBalance: account.openingBalance,
      color: account.color
    };
  }
}
