import { CommonModule } from '@angular/common';
import { Component, OnInit } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterModule } from '@angular/router';
import { of } from 'rxjs';
import { catchError } from 'rxjs/operators';
import { ReportsOverview, ReportSeriesPoint } from '../../models/finance.model';
import { NotificationService } from '../../services/notification.service';
import { ReportService } from '../../services/report.service';
import { SettingsService } from '../../services/settings.service';
import { MoneyPipe } from '../../pipes/money.pipe';

@Component({ selector: 'app-reports-page', standalone: true, imports: [CommonModule, FormsModule, RouterModule, MoneyPipe], templateUrl: './reports-page.component.html', styleUrls: ['./reports-page.component.scss'] })
export class ReportsPageComponent implements OnInit {
  from = this.firstOfMonth();
  to = this.today();
  report: ReportsOverview | null = null;
  loading = true;
  error = '';
  constructor(private readonly service: ReportService, private readonly notifications: NotificationService, readonly settings: SettingsService) {}
  ngOnInit(): void { this.settings.load().subscribe({ error: () => undefined }); this.load(); }
  load(): void { if (!this.from || !this.to || this.from > this.to) { this.error = 'Choose a valid date range.'; return; } this.loading = true; this.error = ''; this.service.overview(this.from, this.to).pipe(catchError(() => of(null))).subscribe(report => { this.report = report; this.loading = false; if (!report) this.error = 'Reports are unavailable. Check the local API and try again.'; }); }
  get net(): number { return Number(this.report?.netCashFlow ?? (this.report?.income || 0) - (this.report?.expenses || 0)); }
  get trend(): ReportSeriesPoint[] { return this.report?.trend || []; }
  get maxAbsNet(): number { return Math.max(...this.trend.map(point => Math.abs(this.trendValue(point))), 1); }
  trendValue(point: ReportSeriesPoint): number { const value = point.net ?? point.income - point.expenses; return Number.isFinite(value) ? value : 0; }
  trendY(point: ReportSeriesPoint): number { return 75 - (this.trendValue(point) / this.maxAbsNet) * 55; }
  get trendPoints(): string { if (!this.trend.length) return ''; const width = 520; const step = this.trend.length === 1 ? width : width / (this.trend.length - 1); return this.trend.map((point, index) => `${Math.round(this.trend.length === 1 ? width / 2 : index * step)},${Math.round(this.trendY(point))}`).join(' '); }
  get previousNet(): number { return Number(this.report?.previousNetCashFlow ?? 0); }
  change(value: number): string { if (!this.previousNet) return 'No comparison yet'; const percentage = Math.round(Math.abs((value - this.previousNet) / Math.abs(this.previousNet)) * 100); return `${percentage}% ${value >= this.previousNet ? 'higher' : 'lower'} than comparison`; }
  maxCategory(): number { return Math.max(...(this.report?.categories || []).map(item => item.amount), 1); }
  drilldown(item: { id?: number; categoryId?: number; accountId?: number; label: string }): Record<string, string | number> { if (item.categoryId) return { categoryId: item.categoryId }; if (item.accountId) return { accountId: item.accountId }; if (item.id) return { categoryId: item.id }; return { q: item.label }; }
  setPreset(preset: 'month' | 'quarter' | 'year'): void { const end = new Date(); const start = new Date(end); if (preset === 'month') start.setDate(1); if (preset === 'quarter') { start.setMonth(Math.floor(end.getMonth() / 3) * 3, 1); } if (preset === 'year') start.setMonth(0, 1); this.from = this.iso(start); this.to = this.iso(end); this.load(); }
  private firstOfMonth(): string { const date = new Date(); date.setDate(1); return this.iso(date); }
  private today(): string { return this.iso(new Date()); }
  private iso(date: Date): string { return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}-${String(date.getDate()).padStart(2, '0')}`; }
}
