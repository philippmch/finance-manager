import { Component } from '@angular/core';
import { NavigationEnd, Router } from '@angular/router';
import { filter } from 'rxjs/operators';

@Component({
  selector: 'app-navbar',
  standalone: false,
  templateUrl: './navbar.component.html',
  styleUrls: ['./navbar.component.scss']
})
export class NavbarComponent {
  isMenuOpen = false;

  readonly navItems = [
    { label: 'Overview', short: 'OV', route: '/dashboard' },
    { label: 'Transactions', short: 'TX', route: '/transactions' },
    { label: 'Accounts', short: 'AC', route: '/accounts' },
    { label: 'Categories', short: 'CA', route: '/categories' },
    { label: 'Planning', short: 'PL', route: '/planning' },
    { label: 'Reports', short: 'RP', route: '/reports' },
    { label: 'Settings', short: 'ST', route: '/settings' }
  ];

  currentSection = 'Overview';

  constructor(router: Router) {
    router.events.pipe(filter(event => event instanceof NavigationEnd)).subscribe(event => {
      const path = (event as NavigationEnd).urlAfterRedirects;
      this.currentSection = this.navItems.find(item => path.startsWith(item.route))?.label ?? 'Overview';
    });
  }

  toggleMenu(): void {
    this.isMenuOpen = !this.isMenuOpen;
  }

  closeMenu(): void {
    this.isMenuOpen = false;
  }
}
