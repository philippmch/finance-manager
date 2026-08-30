import { Pipe, PipeTransform } from '@angular/core';
import { Category } from '../models/finance.model';

@Pipe({ name: 'filterType', standalone: true })
export class FilterTypePipe implements PipeTransform {
  transform(categories: Category[], type: string): number { return categories.filter(category => category.type === type || category.type === 'BOTH').length; }
}
