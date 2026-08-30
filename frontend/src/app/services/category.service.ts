import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Category } from '../models/finance.model';

@Injectable({ providedIn: 'root' })
export class CategoryService {
  private readonly apiUrl = '/api/categories';
  constructor(private readonly http: HttpClient) {}
  list(includeArchived = false) { return this.http.get<Category[]>(this.apiUrl, { params: { includeArchived } }); }
  get(id: number) { return this.http.get<Category>(`${this.apiUrl}/${id}`); }
  create(category: Category) { return this.http.post<Category>(this.apiUrl, category); }
  update(category: Category) { return this.http.put<Category>(`${this.apiUrl}/${category.id}`, category); }
  archive(id: number) { return this.http.delete<void>(`${this.apiUrl}/${id}`); }
  restore(id: number) { return this.http.post<Category>(`${this.apiUrl}/${id}/restore`, {}); }
}
