import { Injectable } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { RecurringRule, TransactionRecord } from '../models/finance.model';

@Injectable({ providedIn: 'root' })
export class RecurringService {
  private readonly apiUrl = '/api/recurring';
  constructor(private readonly http: HttpClient) {}
  list() { return this.http.get<RecurringRule[]>(this.apiUrl); }
  get(id: number) { return this.http.get<RecurringRule>(`${this.apiUrl}/${id}`); }
  create(rule: RecurringRule) { return this.http.post<RecurringRule>(this.apiUrl, rule); }
  update(rule: RecurringRule) { return this.http.put<RecurringRule>(`${this.apiUrl}/${rule.id}`, rule); }
  remove(id: number) { return this.http.delete<void>(`${this.apiUrl}/${id}`); }
  process(through: string) { return this.http.post<TransactionRecord[]>(`${this.apiUrl}/process`, {}, { params: new HttpParams().set('through', through) }); }
}
