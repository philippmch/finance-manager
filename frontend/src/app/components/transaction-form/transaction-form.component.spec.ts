import { FormBuilder } from '@angular/forms';
import { ActivatedRoute, Router } from '@angular/router';
import { TransactionService } from '../../services/transaction.service';
import { TransactionType } from '../../models/transaction.model';
import { TransactionFormComponent } from './transaction-form.component';

describe('TransactionFormComponent', () => {
  function createComponent(service: TransactionService): TransactionFormComponent {
    return new TransactionFormComponent(
      new FormBuilder(),
      service,
      {} as ActivatedRoute,
      {} as Router
    );
  }

  it('rejects whitespace-only descriptions before submission', () => {
    const service = { createTransaction: jasmine.createSpy() } as unknown as TransactionService;
    const component = createComponent(service);
    component.transactionForm.setValue({
      description: '   ',
      amount: 10,
      date: '2025-01-15T14:30:00',
      category: 'Food & Dining',
      type: TransactionType.EXPENSE
    });

    component.onSubmit();

    expect(component.transactionForm.get('description')?.hasError('trimmedRequired')).toBeTrue();
    expect(service.createTransaction).not.toHaveBeenCalled();
  });

  it('rejects amounts with more than two decimal places before submission', () => {
    const service = { createTransaction: jasmine.createSpy() } as unknown as TransactionService;
    const component = createComponent(service);
    component.transactionForm.setValue({
      description: 'Lunch',
      amount: 10.001,
      date: '2025-01-15T14:30:00',
      category: 'Food & Dining',
      type: TransactionType.EXPENSE
    });

    component.onSubmit();

    expect(component.transactionForm.get('amount')?.hasError('twoDecimalPlaces')).toBeTrue();
    expect(service.createTransaction).not.toHaveBeenCalled();
  });
});
