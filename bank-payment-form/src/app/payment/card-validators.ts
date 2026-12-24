import { AbstractControl, ValidationErrors, ValidatorFn } from '@angular/forms';
import { detectBrand } from './card-brand';

/*
 * Validatori forme. Pravila su ista kao u acquirer-bank (LuhnValidator, ExpiryDate,
 * CardPaymentRequest); provera na frontu je samo radi UX-a, banka proverava ponovo.
 * Prazna vrednost se ovde ne prijavljuje: za to služi Validators.required.
 */

export const PAN_MIN_LENGTH = 13;
export const PAN_MAX_LENGTH = 19;
export const EXPIRY_PATTERN = /^(0[1-9]|1[0-2])\/(\d{2})$/;
const CVV_PATTERN = /^\d{3}$/;
const HOLDER_NAME_PATTERN = /^[\p{L} '\-]{2,50}$/u;

/** Uklanja razmake iz PAN-a. */
export function normalizePan(pan: string | null | undefined): string {
  return (pan ?? '').replace(/ /g, '');
}

/** Lunova formula; PAN mora imati 13–19 cifara posle uklanjanja razmaka. */
export function isLuhnValid(pan: string | null | undefined): boolean {
  const digits = normalizePan(pan);
  if (digits.length < PAN_MIN_LENGTH || digits.length > PAN_MAX_LENGTH || !/^\d+$/.test(digits)) {
    return false;
  }
  let sum = 0;
  let doubleIt = false;
  for (let i = digits.length - 1; i >= 0; i--) {
    let d = digits.charCodeAt(i) - 48;
    if (doubleIt) {
      d *= 2;
      if (d > 9) {
        d -= 9;
      }
    }
    sum += d;
    doubleIt = !doubleIt;
  }
  return sum % 10 === 0;
}

/** {pan: true} ako Luhn ne prolazi; {unsupportedBrand: true} ako BIN nije Visa/MC/DinaCard. */
export const panValidator: ValidatorFn = (control: AbstractControl): ValidationErrors | null => {
  const value = control.value as string | null;
  if (!value) {
    return null;
  }
  if (!isLuhnValid(value)) {
    return { pan: true };
  }
  return detectBrand(value) ? null : { unsupportedBrand: true };
};

/**
 * MM/YY; kartica važi do poslednjeg dana navedenog meseca.
 * {expiryFormat: true} za pogrešan format, {expired: true} za istekla kartica.
 *
 * @param now izvor tekućeg vremena (zamenjiv u testovima)
 */
export function expiryValidator(now: () => Date = () => new Date()): ValidatorFn {
  return (control: AbstractControl): ValidationErrors | null => {
    const value = control.value as string | null;
    if (!value) {
      return null;
    }
    const match = EXPIRY_PATTERN.exec(value);
    if (!match) {
      return { expiryFormat: true };
    }
    const month = Number(match[1]);
    const year = 2000 + Number(match[2]);
    const today = now();
    const current = today.getFullYear() * 12 + today.getMonth(); // getMonth: 0–11
    const expiry = year * 12 + (month - 1);
    return current > expiry ? { expired: true } : null;
  };
}

/** Tačno 3 cifre. */
export const cvvValidator: ValidatorFn = (control: AbstractControl): ValidationErrors | null => {
  const value = control.value as string | null;
  return !value || CVV_PATTERN.test(value) ? null : { cvv: true };
};

/** 2–50 karaktera: slova (i sa kvačicama), razmak, crtica, apostrof. */
export const holderNameValidator: ValidatorFn = (
  control: AbstractControl,
): ValidationErrors | null => {
  const value = control.value as string | null;
  return !value || HOLDER_NAME_PATTERN.test(value) ? null : { holderName: true };
};

/** Formatira PAN u grupe po 4 cifre dok se kuca (najviše 19 cifara). */
export function formatPan(raw: string): string {
  const digits = raw.replace(/\D/g, '').substring(0, PAN_MAX_LENGTH);
  return digits.replace(/(\d{4})(?=\d)/g, '$1 ');
}

/** Formatira datum isteka u MM/YY dok se kuca; kosa crta se dodaje tek posle treće cifre. */
export function formatExpiry(raw: string): string {
  const digits = raw.replace(/\D/g, '').substring(0, 4);
  return digits.length > 2 ? `${digits.substring(0, 2)}/${digits.substring(2)}` : digits;
}
