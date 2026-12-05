import { FormControl } from '@angular/forms';
import {
  cvvValidator,
  expiryValidator,
  formatExpiry,
  formatPan,
  holderNameValidator,
  isLuhnValid,
  normalizePan,
  panValidator,
} from './card-validators';

describe('card-validators', () => {
  describe('Luhn (isLuhnValid)', () => {
    [
      '4111111111111111', // Visa
      '5555555555554444', // Mastercard
      '4012888888881881', // Visa
      '9891000000000003', // DinaCard
      '2223000048400011', // Mastercard 2-serija
      '4222222222222', // 13 cifara
      '4111 1111 1111 1111', // razmaci su dozvoljeni
    ].forEach((pan) =>
      it(`prihvata ${pan}`, () => {
        expect(isLuhnValid(pan)).toBeTrue();
      }),
    );

    [
      '4111111111111112', // pogrešna kontrolna cifra
      '5555555555554445',
      '411111111111', // 12 cifara: prekratko
      '41111111111111111111', // 20 cifara: predugačko
      '4111-1111-1111-1111', // crtice nisu dozvoljene
      '4111a11111111111',
      '',
    ].forEach((pan) =>
      it(`odbija "${pan}"`, () => {
        expect(isLuhnValid(pan)).toBeFalse();
      }),
    );

    it('odbija null i undefined', () => {
      expect(isLuhnValid(null)).toBeFalse();
      expect(isLuhnValid(undefined)).toBeFalse();
    });
  });

  describe('panValidator', () => {
    const validate = (value: string) => panValidator(new FormControl(value));

    it('prihvata ispravne Visa, Mastercard i DinaCard brojeve', () => {
      expect(validate('4111 1111 1111 1111')).toBeNull();
      expect(validate('5555555555554444')).toBeNull();
      expect(validate('9891000000000003')).toBeNull();
    });

    it('prijavljuje pogrešan Luhn kao "pan"', () => {
      expect(validate('4111111111111112')).toEqual({ pan: true });
    });

    it('prijavljuje ispravan Luhn sa nepodržanim BIN-om kao "unsupportedBrand"', () => {
      expect(validate('6011111111111117')).toEqual({ unsupportedBrand: true }); // Discover
      expect(validate('378282246310005')).toEqual({ unsupportedBrand: true }); // Amex
      expect(validate('3530111333300000')).toEqual({ unsupportedBrand: true }); // JCB
    });

    it('praznu vrednost prepušta Validators.required', () => {
      expect(validate('')).toBeNull();
    });
  });

  describe('expiryValidator (MM/YY, nije istekla)', () => {
    const at = (iso: string) => expiryValidator(() => new Date(iso));

    ['00/29', '13/29', '1/29', '12/2029', '12-29', '1229', ' 12/29', 'ab/cd'].forEach((value) =>
      it(`odbija format "${value}"`, () => {
        expect(at('2026-12-02T10:00:00')(new FormControl(value))).toEqual({ expiryFormat: true });
      }),
    );

    it('kartica važi do poslednjeg dana meseca isteka', () => {
      const control = new FormControl('12/29');
      expect(at('2029-12-01T00:00:00')(control)).toBeNull();
      expect(at('2029-12-31T23:59:59')(control)).toBeNull();
      expect(at('2030-01-01T00:00:00')(control)).toEqual({ expired: true }); // prelaz godine
    });

    it('prošli mesec je istekao, tekući i budući nisu', () => {
      const now = at('2026-12-02T10:00:00');
      expect(now(new FormControl('11/26'))).toEqual({ expired: true });
      expect(now(new FormControl('12/25'))).toEqual({ expired: true });
      expect(now(new FormControl('12/26'))).toBeNull();
      expect(now(new FormControl('01/27'))).toBeNull();
    });

    it('praznu vrednost prepušta Validators.required', () => {
      expect(at('2026-12-02T10:00:00')(new FormControl(''))).toBeNull();
    });
  });

  describe('cvvValidator', () => {
    it('prihvata tačno 3 cifre', () => {
      expect(cvvValidator(new FormControl('123'))).toBeNull();
      expect(cvvValidator(new FormControl('007'))).toBeNull();
    });

    ['12', '1234', '12a', ' 123', '-12'].forEach((value) =>
      it(`odbija "${value}"`, () => {
        expect(cvvValidator(new FormControl(value))).toEqual({ cvv: true });
      }),
    );
  });

  describe('holderNameValidator', () => {
    ['Petar Petrović', 'ĐORĐE ŠARIĆ', "O'Neil", 'Ana-Marija Žić', 'Jo', 'А'.repeat(2)].forEach(
      (value) =>
        it(`prihvata "${value}"`, () => {
          expect(holderNameValidator(new FormControl(value))).toBeNull();
        }),
    );

    ['P', 'Petar2', '<script>', 'Petar.Petrović', 'a'.repeat(51), 'Petar_Petrović'].forEach(
      (value) =>
        it(`odbija "${value}"`, () => {
          expect(holderNameValidator(new FormControl(value))).toEqual({ holderName: true });
        }),
    );
  });

  describe('formatiranje unosa', () => {
    it('PAN deli u grupe po 4 i odbacuje sve osim cifara', () => {
      expect(formatPan('4111111111111111')).toBe('4111 1111 1111 1111');
      expect(formatPan('4111-1111 11')).toBe('4111 1111 11');
      expect(formatPan('4'.repeat(25))).toBe(formatPan('4'.repeat(19)));
      expect(normalizePan(formatPan('9891000000000003'))).toBe('9891000000000003');
    });

    it('datum dobija kosu crtu tek posle treće cifre', () => {
      expect(formatExpiry('1')).toBe('1');
      expect(formatExpiry('12')).toBe('12');
      expect(formatExpiry('122')).toBe('12/2');
      expect(formatExpiry('1229')).toBe('12/29');
      expect(formatExpiry('12/299')).toBe('12/29');
    });
  });
});
