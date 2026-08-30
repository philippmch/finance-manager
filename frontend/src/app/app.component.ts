import { Component } from '@angular/core';
import { SettingsService } from './services/settings.service';

@Component({
  selector: 'app-root',
  standalone: false,
  templateUrl: './app.component.html',
  styleUrls: ['./app.component.scss']
})
export class AppComponent {
  title = 'Finance Manager';

  constructor(settings: SettingsService) {
    // Load once at the shell boundary so deep links receive the saved
    // currency, locale, and theme before their first meaningful render.
    settings.load().subscribe({ error: () => undefined });
  }
}
