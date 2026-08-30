import { Injectable } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';
import { Transaction, TransactionType } from '../models/transaction.model';
import { toLocalDateTime } from '../utils/date-time.util';
import {
  PagedResult,
  TransactionQuery,
  TransactionRecord,
  TransferRequest
} from '../models/finance.model';

@Injectable({
  providedIn: 'root'
})
export class TransactionService {
  private readonly apiUrl = '/api/transactions';

  constructor(private http: HttpClient) { }

  // Get all transactions
  getAllTransactions(): Observable<Transaction[]> {
    return this.http.get<Transaction[]>(this.apiUrl);
  }

  // Get transaction by ID
  getTransactionById(id: number): Observable<Transaction> {
    return this.http.get<Transaction>(`${this.apiUrl}/${id}`);
  }

  getRecordById(id: number): Observable<TransactionRecord> {
    return this.http.get<TransactionRecord>(`${this.apiUrl}/${id}`);
  }

  // Create a new transaction
  createTransaction(transaction: Transaction): Observable<Transaction> {
    return this.http.post<Transaction>(this.apiUrl, transaction);
  }

  // Update an existing transaction
  updateTransaction(transaction: Transaction): Observable<Transaction> {
    return this.http.put<Transaction>(`${this.apiUrl}/${transaction.id}`, transaction);
  }

  // Delete a transaction
  deleteTransaction(id: number): Observable<void> {
    return this.http.delete<void>(`${this.apiUrl}/${id}`);
  }

  // Get transactions by type (INCOME or EXPENSE)
  getTransactionsByType(type: TransactionType): Observable<Transaction[]> {
    return this.http.get<Transaction[]>(`${this.apiUrl}/type/${type}`);
  }

  // Get transactions by category
  getTransactionsByCategory(category: string): Observable<Transaction[]> {
    return this.http.get<Transaction[]>(`${this.apiUrl}/category/${encodeURIComponent(category)}`);
  }

  // Get transactions between two dates
  getTransactionsBetweenDates(startDate: string | Date, endDate: string | Date): Observable<Transaction[]> {
    const params = new HttpParams()
      .set('startDate', toLocalDateTime(startDate))
      .set('endDate', toLocalDateTime(endDate));

    return this.http.get<Transaction[]>(`${this.apiUrl}/date-range`, { params });
  }

  // Get transactions by description (partial match)
  getTransactionsByDescription(description: string): Observable<Transaction[]> {
    const params = new HttpParams().set('description', description);
    return this.http.get<Transaction[]>(`${this.apiUrl}/search`, { params });
  }

  // Get financial summary (income, expenses, balance)
  getFinancialSummary(): Observable<{totalIncome: number, totalExpenses: number, balance: number}> {
    return this.http.get<{totalIncome: number, totalExpenses: number, balance: number}>(`${this.apiUrl}/summary`);
  }

  /** Server-side query used by the full transactions workspace. */
  query(query: TransactionQuery = {}): Observable<PagedResult<TransactionRecord>> {
    let params = new HttpParams();
    Object.entries(query).forEach(([key, value]) => {
      if (value !== undefined && value !== null && value !== '') {
        params = params.set(key, String(value));
      }
    });
    return this.http.get<PagedResult<TransactionRecord>>(`${this.apiUrl}/query`, { params });
  }

  createRecord(transaction: TransactionRecord): Observable<TransactionRecord> {
    return this.http.post<TransactionRecord>(this.apiUrl, transaction);
  }

  updateRecord(transaction: TransactionRecord): Observable<TransactionRecord> {
    return this.http.put<TransactionRecord>(`${this.apiUrl}/${transaction.id}`, transaction);
  }

  deleteRecord(id: number): Observable<void> {
    return this.http.delete<void>(`${this.apiUrl}/${id}`);
  }

  restore(id: number): Observable<TransactionRecord> {
    return this.http.post<TransactionRecord>(`${this.apiUrl}/${id}/restore`, {});
  }

  transfer(request: TransferRequest): Observable<TransactionRecord[]> {
    return this.http.post<TransactionRecord[]>('/api/transfers', request);
  }

  deleteTransfer(groupId: string | number): Observable<void> {
    return this.http.delete<void>(`/api/transfers/${encodeURIComponent(String(groupId))}`);
  }

  restoreTransfer(groupId: string | number): Observable<TransactionRecord[]> {
    return this.http.post<TransactionRecord[]>(`/api/transfers/${encodeURIComponent(String(groupId))}/restore`, {});
  }
}
