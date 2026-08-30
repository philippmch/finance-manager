import { Injectable } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { BackupDocument, ImportPreview, TransactionRecord } from '../models/finance.model';

@Injectable({ providedIn: 'root' })
export class DataService {
  constructor(private readonly http: HttpClient) {}
  exportJson() { return this.http.get('/api/data/export', { responseType: 'blob' }); }
  restoreJson(payload: BackupDocument) {
    return this.http.post<void>('/api/data/restore', payload);
  }
  exportTransactionsCsv(from?: string, to?: string) {
    let params = new HttpParams();
    if (from) params = params.set('from', from);
    if (to) params = params.set('to', to);
    return this.http.get('/api/data/transactions.csv', { responseType: 'blob', params });
  }
  importTransactionsCsv(file: File, dryRun = true) {
    const body = new FormData();
    body.append('file', file, file.name);
    return this.http.post<ImportPreview | TransactionRecord[]>('/api/data/transactions/import', body, {
      params: new HttpParams().set('dryRun', dryRun)
    });
  }
}
