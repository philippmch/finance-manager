import { Injectable, signal } from '@angular/core';

export type NotificationTone = 'success' | 'info' | 'warning' | 'error';

export interface NotificationMessage {
  id: number;
  tone: NotificationTone;
  title: string;
  message?: string;
  actionLabel?: string;
  action?: () => void;
}

@Injectable({ providedIn: 'root' })
export class NotificationService {
  readonly messages = signal<NotificationMessage[]>([]);
  private nextId = 1;

  show(tone: NotificationTone, title: string, message?: string, action?: { label: string; run: () => void }): number {
    const id = this.nextId++;
    this.messages.update(current => [...current, {
      id,
      tone,
      title,
      message,
      actionLabel: action?.label,
      action: action?.run
    }]);
    if (!action) {
      window.setTimeout(() => this.dismiss(id), 5000);
    }
    return id;
  }

  success(title: string, message?: string): number { return this.show('success', title, message); }
  info(title: string, message?: string): number { return this.show('info', title, message); }
  warning(title: string, message?: string): number { return this.show('warning', title, message); }
  error(title: string, message?: string): number { return this.show('error', title, message); }

  dismiss(id: number): void {
    this.messages.update(current => current.filter(message => message.id !== id));
  }
}
