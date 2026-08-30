import { FormBuilder } from '@angular/forms';
import { of } from 'rxjs';
import { Category } from '../../models/finance.model';
import { CategoryService } from '../../services/category.service';
import { NotificationService } from '../../services/notification.service';
import { CategoriesPageComponent } from './categories-page.component';

describe('CategoriesPageComponent recovery', () => {
  let component: CategoriesPageComponent;
  let service: jasmine.SpyObj<CategoryService>;
  let notifications: jasmine.SpyObj<NotificationService>;

  beforeEach(() => {
    service = jasmine.createSpyObj<CategoryService>('CategoryService', ['list', 'create', 'update', 'archive', 'restore']);
    notifications = jasmine.createSpyObj<NotificationService>('NotificationService', ['success', 'error']);
    service.list.and.returnValue(of([]));
    service.create.and.returnValue(of({} as Category));
    service.update.and.returnValue(of({} as Category));
    service.archive.and.returnValue(of(void 0));
    service.restore.and.returnValue(of({} as Category));
    component = new CategoriesPageComponent(new FormBuilder(), service, notifications);
  });

  it('keeps archived categories out of the generic editor and restores explicitly', () => {
    const archived: Category = { id: 5, name: 'Old food', type: 'EXPENSE', archived: true };
    component.openEdit(archived);
    expect(component.editorOpen).toBeFalse();
    component.askRestore(archived);
    component.restore();
    expect(service.restore).toHaveBeenCalledWith(5);
  });
});
