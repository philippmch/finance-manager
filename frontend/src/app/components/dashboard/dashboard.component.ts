import { Component, OnInit } from '@angular/core';
import { TransactionService } from '../../services/transaction.service';
import { Transaction } from '../../models/transaction.model';
import { forkJoin, of } from 'rxjs';
import { catchError } from 'rxjs/operators';
import {
  calculateExpenseTotal,
  localDateTimeToDate,
  roundToCents,
  startOfLocalDay,
  startOfLocalMonth,
  startOfLocalWeek,
  startOfLocalYear,
  toLocalDateTime
} from '../../utils/date-time.util';

@Component({
  selector: 'app-dashboard',
  standalone: false,
  templateUrl: './dashboard.component.html',
  styleUrls: ['./dashboard.component.scss']
})
export class DashboardComponent implements OnInit {
  totalIncome: number = 0;
  totalExpenses: number = 0;
  balance: number = 0;
  summaryLoading = true;
  summaryError: string | null = null;
  
  dailyExpenses: number | null = null;
  weeklyExpenses: number | null = null;
  monthlyExpenses: number | null = null;
  yearlyExpenses: number | null = null;
  
  recentTransactions: Transaction[] = [];
  isLoading: boolean = true;
  recentError: string | null = null;
  periodLoading = true;
  periodError: string | null = null;

  constructor(private transactionService: TransactionService) { }

  ngOnInit(): void {
    this.loadFinancialSummary();
    this.loadRecentTransactions();
    this.loadPeriodExpenses();
  }

  loadFinancialSummary(): void {
    this.summaryLoading = true;
    this.summaryError = null;
    this.transactionService.getFinancialSummary().subscribe({
      next: (summary) => {
        this.totalIncome = roundToCents(summary.totalIncome);
        this.totalExpenses = roundToCents(summary.totalExpenses);
        this.balance = roundToCents(summary.balance);
        this.summaryLoading = false;
      },
      error: (err) => {
        this.summaryError = 'Financial summary is unavailable. Try refreshing the page.';
        this.summaryLoading = false;
        console.error(err);
      }
    });
  }

  loadRecentTransactions(): void {
    this.transactionService.getAllTransactions().subscribe({
      next: (transactions) => {
        this.recentError = null;
        this.recentTransactions = transactions
          .sort((a, b) => this.localDateTimeMilliseconds(b.date) - this.localDateTimeMilliseconds(a.date))
          .slice(0, 5);
        this.isLoading = false;
      },
      error: (err) => {
        this.recentError = 'Failed to load recent transactions';
        this.isLoading = false;
        console.error(err);
      }
    });
  }

  loadPeriodExpenses(): void {
    this.periodLoading = true;
    this.periodError = null;
    this.dailyExpenses = null;
    this.weeklyExpenses = null;
    this.monthlyExpenses = null;
    this.yearlyExpenses = null;
    const today = new Date();
    const nowFormatted = toLocalDateTime(today);
    const dayStart = startOfLocalDay(today);
    const weekStart = startOfLocalWeek(today);
    const monthStart = startOfLocalMonth(today);
    const yearStart = startOfLocalYear(today);

    const request = (start: Date) => this.transactionService
      .getTransactionsBetweenDates(toLocalDateTime(start), nowFormatted)
      .pipe(catchError(() => of(null)));

    forkJoin({
      daily: request(dayStart),
      weekly: request(weekStart),
      monthly: request(monthStart),
      yearly: request(yearStart)
    }).subscribe({
      next: ({ daily, weekly, monthly, yearly }) => {
        const periods = [daily, weekly, monthly, yearly];
        this.periodError = periods.some(period => period === null)
          ? 'Some expense totals could not be loaded. Try refreshing the page.'
          : null;
        this.dailyExpenses = daily === null ? null : calculateExpenseTotal(daily);
        this.weeklyExpenses = weekly === null ? null : calculateExpenseTotal(weekly);
        this.monthlyExpenses = monthly === null ? null : calculateExpenseTotal(monthly);
        this.yearlyExpenses = yearly === null ? null : calculateExpenseTotal(yearly);
        this.periodLoading = false;
      },
      error: (err) => {
        this.periodError = 'Failed to load expense totals. Try refreshing the page.';
        this.periodLoading = false;
        console.error(err);
      }
    });
  }

  private localDateTimeMilliseconds(value: string): number {
    return localDateTimeToDate(value)?.getTime() ?? 0;
  }
}
