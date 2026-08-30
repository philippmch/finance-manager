import { Component, Input } from '@angular/core';

@Component({
  selector: 'app-summary-card',
  standalone: false,
  templateUrl: './summary-card.component.html',
  styleUrls: ['./summary-card.component.scss']
})
export class SummaryCardComponent {
  @Input() title: string = '';
  @Input() amount: number = 0;
  @Input() isPositive: boolean = true;

  get icon(): string {
    const normalized = this.title.trim().toLowerCase();

    switch (normalized) {
      case 'balance':
        return '💰';
      case 'income':
        return '📈';
      case 'expenses':
      case 'expense':
        return '🧾';
      default:
        return this.isPositive ? '✨' : '⚠️';
    }
  }

  get subtitle(): string {
    const normalized = this.title.trim().toLowerCase();

    switch (normalized) {
      case 'balance':
        return 'Current available balance';
      case 'income':
        return 'Total income received';
      case 'expenses':
      case 'expense':
        return 'Outgoing spending to date';
      default:
        return this.isPositive ? 'Positive performance' : 'Needs attention';
    }
  }
}
