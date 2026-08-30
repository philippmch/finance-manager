import { Component, ChangeDetectionStrategy } from '@angular/core';
import { NotificationService } from '../../services/notification.service';

@Component({
  selector: 'app-notification-host',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="toast-region" aria-live="polite" aria-atomic="false">
      @for (message of notifications.messages(); track message.id) {
        <article class="toast" [class]="'toast toast--' + message.tone" role="status">
          <div class="toast-copy">
            <strong>{{ message.title }}</strong>
            @if (message.message) { <span>{{ message.message }}</span> }
          </div>
          @if (message.actionLabel) {
            <button type="button" class="toast-action" (click)="message.action?.(); notifications.dismiss(message.id)">{{ message.actionLabel }}</button>
          }
          <button type="button" class="toast-close" (click)="notifications.dismiss(message.id)" [attr.aria-label]="'Dismiss ' + message.title">×</button>
        </article>
      }
    </div>
  `,
  styles: [`
    :host { position: fixed; inset: auto 1rem 1rem auto; z-index: 50; }
    .toast-region { display: grid; gap: .65rem; width: min(24rem, calc(100vw - 2rem)); }
    .toast { display: flex; align-items: flex-start; gap: .75rem; padding: .9rem 1rem; background: var(--surface-strong); border: 1px solid var(--line-strong); border-left: 4px solid var(--accent); border-radius: .75rem; box-shadow: var(--shadow-md); }
    .toast--error { border-left-color: var(--danger); } .toast--warning { border-left-color: var(--warning); }
    .toast-copy { display: grid; gap: .15rem; flex: 1; font-size: .875rem; } .toast-copy span { color: var(--ink-muted); }
    .toast-action, .toast-close { border: 0; background: transparent; color: var(--accent-strong); cursor: pointer; font: inherit; font-weight: 700; }
    .toast-close { color: var(--ink-muted); font-size: 1.1rem; line-height: 1; }
  `]
})
export class NotificationHostComponent {
  constructor(readonly notifications: NotificationService) {}
}
