import { ElementRef } from '@angular/core';
import { AccessibleModalDirective } from './accessible-modal.directive';

describe('AccessibleModalDirective', () => {
  let root: HTMLElement;
  let previous: HTMLButtonElement;
  let backdrop: HTMLDivElement;
  let first: HTMLButtonElement;
  let last: HTMLButtonElement;
  let directive: AccessibleModalDirective;

  beforeEach(() => {
    root = document.createElement('app-root');
    previous = document.createElement('button');
    previous.textContent = 'Open';
    root.appendChild(previous);
    backdrop = document.createElement('div');
    backdrop.className = 'dialog-backdrop';
    const dialog = document.createElement('section');
    dialog.setAttribute('role', 'dialog');
    first = document.createElement('button');
    first.textContent = 'Cancel';
    last = document.createElement('button');
    last.textContent = 'Save';
    dialog.append(first, last);
    backdrop.appendChild(dialog);
    root.appendChild(backdrop);
    document.body.appendChild(root);
    previous.focus();
    directive = new AccessibleModalDirective(new ElementRef(backdrop));
    directive.ngAfterViewInit();
  });

  afterEach(() => {
    directive.ngOnDestroy();
    root.remove();
  });

  it('focuses the first control, traps Tab in both directions, and restores focus', async () => {
    await Promise.resolve();
    expect(document.activeElement).toBe(first);
    last.focus();
    last.dispatchEvent(new KeyboardEvent('keydown', { key: 'Tab', bubbles: true }));
    expect(document.activeElement).toBe(first);
    first.focus();
    first.dispatchEvent(new KeyboardEvent('keydown', { key: 'Tab', shiftKey: true, bubbles: true }));
    expect(document.activeElement).toBe(last);
    directive.ngOnDestroy();
    expect(document.activeElement).toBe(previous);
  });

  it('inerts the shell siblings while the dialog is open', () => {
    expect(previous.hasAttribute('inert')).toBeTrue();
    directive.ngOnDestroy();
    expect(previous.hasAttribute('inert')).toBeFalse();
  });
});
