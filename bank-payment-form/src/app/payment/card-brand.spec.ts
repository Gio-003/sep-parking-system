import { detectBrand } from './card-brand';
import { safeRedirectUrl } from './redirector';

describe('detectBrand (BIN)', () => {
  it('prepoznaje Visu od prve cifre 4', () => {
    expect(detectBrand('4')).toBe('VISA');
    expect(detectBrand('4111 1111')).toBe('VISA');
  });

  it('prepoznaje Mastercard 51–55', () => {
    expect(detectBrand('51')).toBe('MASTERCARD');
    expect(detectBrand('5555555555554444')).toBe('MASTERCARD');
    expect(detectBrand('50')).toBeNull();
    expect(detectBrand('56')).toBeNull();
  });

  it('prepoznaje Mastercard 2221–2720 tek uz 4 cifre', () => {
    expect(detectBrand('222')).toBeNull();
    expect(detectBrand('2221')).toBe('MASTERCARD');
    expect(detectBrand('2720')).toBe('MASTERCARD');
    expect(detectBrand('2220')).toBeNull();
    expect(detectBrand('2721')).toBeNull();
  });

  it('prepoznaje DinaCard 9891', () => {
    expect(detectBrand('989')).toBeNull();
    expect(detectBrand('9891')).toBe('DINACARD');
    expect(detectBrand('9891 0000 0000 0003')).toBe('DINACARD');
  });

  it('vraća null za prazan, nepodržan ili nenumerički unos', () => {
    expect(detectBrand('')).toBeNull();
    expect(detectBrand(null)).toBeNull();
    expect(detectBrand('6011')).toBeNull(); // Discover
    expect(detectBrand('3782')).toBeNull(); // Amex
    expect(detectBrand('4a')).toBeNull();
  });
});

describe('safeRedirectUrl', () => {
  it('propušta samo http i https', () => {
    expect(safeRedirectUrl('http://localhost:8083/return?status=RESERVED')).toBe(
      'http://localhost:8083/return?status=RESERVED',
    );
    expect(safeRedirectUrl('https://psp.example/return')).toBe('https://psp.example/return');
  });

  it('odbija javascript:, data:, relativne i neispravne URL-ove', () => {
    expect(safeRedirectUrl('javascript:alert(1)')).toBeNull();
    expect(safeRedirectUrl('data:text/html,<b>x</b>')).toBeNull();
    expect(safeRedirectUrl('/relative')).toBeNull();
    expect(safeRedirectUrl('nije url')).toBeNull();
    expect(safeRedirectUrl(null)).toBeNull();
  });
});
