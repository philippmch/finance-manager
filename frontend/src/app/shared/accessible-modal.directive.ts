import { AfterViewInit, Directive, ElementRef, OnDestroy } from '@angular/core';

/**
 * Shared behavior for the small confirmation/editor overlays in the local app.
 * The existing markup keeps dialog semantics close to its feature, while this
 * directive owns the keyboard and focus contract consistently.
 */
@Directive({ selector: '.dialog-backdrop', standalone: true })
export class AccessibleModalDirective implements AfterViewInit, OnDestroy {
  private previousFocus: HTMLElement | null = null;
  private focusables: HTMLElement[] = [];
  private readonly inertElements: HTMLElement[] = [];
  private readonly hadInert = new Map<HTMLElement, boolean>();

  constructor(private readonly element: ElementRef<HTMLElement>) {}

  ngAfterViewInit(): void {
    const host = this.element.nativeElement;
    this.previousFocus = document.activeElement instanceof HTMLElement ? document.activeElement : null;
    this.focusables = this.findFocusables(host);
    this.inertBackground(host);
    queueMicrotask(() => (this.focusables[0] || host.querySelector<HTMLElement>('[role="dialog"], [role="alertdialog"]'))?.focus());
    host.addEventListener('keydown', this.onKeydown);
  }

  ngOnDestroy(): void {
    const host = this.element.nativeElement;
    host.removeEventListener('keydown', this.onKeydown);
    this.inertElements.forEach(item => {
      if (this.hadInert.get(item)) item.setAttribute('inert', '');
      else item.removeAttribute('inert');
    });
    if (this.previousFocus?.isConnected) this.previousFocus.focus();
  }

  private readonly onKeydown = (event: KeyboardEvent): void => {
    if (event.key !== 'Tab') return;
    this.focusables = this.findFocusables(this.element.nativeElement);
    if (!this.focusables.length) {
      event.preventDefault();
      this.element.nativeElement.querySelector<HTMLElement>('[role="dialog"], [role="alertdialog"]')?.focus();
      return;
    }
    const first = this.focusables[0];
    const last = this.focusables[this.focusables.length - 1];
    if (event.shiftKey && document.activeElement === first) {
      event.preventDefault();
      last.focus();
    } else if (!event.shiftKey && document.activeElement === last) {
      event.preventDefault();
      first.focus();
    }
  };

  private findFocusables(host: HTMLElement): HTMLElement[] {
    return Array.from(host.querySelectorAll<HTMLElement>('button, [href], input, select, textarea, [tabindex]:not([tabindex="-1"])'))
      .filter(item => !item.hasAttribute('disabled') && item.getAttribute('aria-hidden') !== 'true');
  }

  private inertBackground(host: HTMLElement): void {
    const root = host.closest('app-root');
    if (!root) return;
    let child: Element = host;
    let parent: Element | null = host.parentElement;
    while (parent && parent !== root.parentElement) {
      Array.from(parent.children).filter(item => item !== child).forEach(item => {
        const element = item as HTMLElement;
        if (element === root || element.contains(host)) return;
        this.inertElements.push(element);
        this.hadInert.set(element, element.hasAttribute('inert'));
        element.setAttribute('inert', '');
      });
      if (parent === root) break;
      child = parent;
      parent = parent.parentElement;
    }
  }
}
