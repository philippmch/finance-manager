import { of } from 'rxjs';
import { AppComponent } from './app.component';
import { DEFAULT_SETTINGS, SettingsService } from './services/settings.service';

describe('AppComponent', () => {
  it('bootstraps the shared settings load for deep-linked feature routes', () => {
    const settings = jasmine.createSpyObj<SettingsService>('SettingsService', ['load']);
    settings.load.and.returnValue(of(DEFAULT_SETTINGS));

    const app = new AppComponent(settings);

    expect(app.title).toBe('Finance Manager');
    expect(settings.load).toHaveBeenCalledTimes(1);
  });
});
