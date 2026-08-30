import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Goal } from '../models/finance.model';

@Injectable({ providedIn: 'root' })
export class GoalService {
  private readonly apiUrl = '/api/goals';
  constructor(private readonly http: HttpClient) {}
  list(includeArchived = false) { return this.http.get<Goal[]>(this.apiUrl, { params: { includeArchived } }); }
  get(id: number) { return this.http.get<Goal>(`${this.apiUrl}/${id}`); }
  create(goal: Goal) { return this.http.post<Goal>(this.apiUrl, this.payload(goal)); }
  update(goal: Goal) { return this.http.put<Goal>(`${this.apiUrl}/${goal.id}`, this.payload(goal)); }
  archive(id: number) { return this.http.delete<void>(`${this.apiUrl}/${id}`); }
  restore(id: number) { return this.http.post<Goal>(`${this.apiUrl}/${id}/restore`, {}); }
  private payload(goal: Goal): Pick<Goal, 'name' | 'targetAmount' | 'currentAmount' | 'targetDate' | 'accountId' | 'color' | 'notes'> { return { name: goal.name, targetAmount: goal.targetAmount, currentAmount: goal.currentAmount, targetDate: goal.targetDate, accountId: goal.accountId, color: goal.color, notes: goal.notes }; }
}
