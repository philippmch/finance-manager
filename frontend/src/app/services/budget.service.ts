import { Injectable } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Budget, BudgetProgress } from '../models/finance.model';

@Injectable({ providedIn: 'root' })
export class BudgetService {
  private readonly apiUrl = '/api/budgets';
  constructor(private readonly http: HttpClient) {}
  list() { return this.http.get<Budget[]>(this.apiUrl); }
  progress(period: string) { return this.http.get<BudgetProgress[]>(`${this.apiUrl}/progress`, { params: new HttpParams().set('period', period) }); }
  create(budget: Budget) { return this.http.post<Budget>(this.apiUrl, this.payload(budget)); }
  update(budget: Budget) { return this.http.put<Budget>(`${this.apiUrl}/${budget.id}`, this.payload(budget)); }
  remove(id: number) { return this.http.delete<void>(`${this.apiUrl}/${id}`); }
  private payload(budget: Budget): Pick<Budget, 'categoryId' | 'period' | 'amount'> & { rollover: boolean } { return { categoryId: budget.categoryId, period: budget.period, amount: budget.amount, rollover: budget.rollover ?? false }; }
}
