import { MoneyPipe } from './money.pipe';

describe('MoneyPipe', () => {
  const settings = {
    settings: () => ({ currency: 'EUR', locale: 'en-IE', firstDayOfWeek: 1, theme: 'SYSTEM' }),
    currencyCode: () => 'EUR'
  };
  const pipe = new MoneyPipe(settings as never);

  it('parses Angular digitsInfo for whole and decimal values', () => {
    expect(pipe.transform(12, '1.0-0')).toContain('€12');
    expect(pipe.transform(12.5, '1.2-2')).toContain('€12.50');
    expect(pipe.transform(12.5, '3.2-2')).toContain('€012.50');
  });

  it('keeps negative and large values numeric', () => {
    expect(pipe.transform(-42.3)).toContain('-€42.30');
    expect(pipe.transform(123456789012.34)).toContain('123,456,789,012.34');
  });

  it('uses a safe placeholder for invalid values and digits specs', () => {
    expect(pipe.transform(Number.NaN)).toBe('—');
    expect(pipe.transform(12.345, 'not-a-digits-spec')).toContain('€12.35');
  });
});
