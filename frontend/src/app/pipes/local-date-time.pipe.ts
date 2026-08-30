import { Inject, LOCALE_ID, Pipe, PipeTransform } from '@angular/core';
import { formatDate } from '@angular/common';
import { DateTimeLike, parseLocalDateTime } from '../utils/date-time.util';

@Pipe({
  name: 'localDateTime',
  standalone: false
})
export class LocalDateTimePipe implements PipeTransform {
  constructor(@Inject(LOCALE_ID) private readonly locale: string) {}

  transform(value: DateTimeLike): string {
    const date = parseLocalDateTime(value);
    return date ? formatDate(date, 'medium', this.locale) : '';
  }
}
