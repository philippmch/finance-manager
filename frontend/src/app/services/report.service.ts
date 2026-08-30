import { Injectable } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { map } from 'rxjs/operators';
import { ReportsOverview } from '../models/finance.model';

type ApiBreakdown = {
  id?: number;
  categoryId?: number;
  accountId?: number;
  name?: string;
  label?: string;
  amount?: number;
  balance?: number;
  color?: string;
  currency?: string;
  percentage?: number;
};

type ApiReport = ReportsOverview & {
  monthlyTrend?: ReportsOverview['trend'];
  spendingByCategory?: ApiBreakdown[];
  accountBalances?: ApiBreakdown[];
};

@Injectable({ providedIn: 'root' })
export class ReportService {
  constructor(private readonly http: HttpClient) {}
  overview(from: string, to: string) {
    return this.http.get<ReportsOverview>('/api/reports/overview', {
      params: new HttpParams().set('from', from).set('to', to)
    }).pipe(map(value => this.normalise(value as ApiReport)));
  }

  private normalise(value: ApiReport): ReportsOverview {
    return {
      ...value,
      trend: value.trend ?? value.monthlyTrend ?? [],
      categories: this.breakdowns(value.categories as ApiBreakdown[] | undefined ?? value.spendingByCategory),
      accounts: this.breakdowns(value.accounts as ApiBreakdown[] | undefined ?? value.accountBalances, true)
    };
  }

  private breakdowns(items: ApiBreakdown[] | undefined, derivePercentage = false) {
    const values = (items ?? []).map(item => Number(item.amount ?? item.balance ?? 0));
    const total = values.reduce((sum, amount) => sum + Math.abs(amount), 0);
    return (items ?? []).map((item, index) => ({
      id: item.id,
      categoryId: item.categoryId,
      accountId: item.accountId,
      label: item.label || item.name || 'Unlabelled',
      amount: values[index],
      color: item.color,
      currency: item.currency,
      percentage: item.percentage ?? (derivePercentage && total > 0 ? Math.round(Math.abs(values[index]) / total * 10000) / 100 : undefined)
    }));
  }
}
