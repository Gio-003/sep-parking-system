/** Kartične šeme koje banka prihvata (isto kao CardBrand.java u acquirer-bank). */
export type CardBrand = 'VISA' | 'MASTERCARD' | 'DINACARD';

export const SUPPORTED_BRANDS: readonly CardBrand[] = ['VISA', 'MASTERCARD', 'DINACARD'];

/**
 * Prepoznaje brend po BIN prefiksu dok korisnik kuca:
 * 9891 = DinaCard, 4 = Visa, 51–55 i 2221–2720 = Mastercard.
 * DinaCard se proverava prvi jer je najspecifičniji prefiks. Razmaci se ignorišu.
 *
 * @returns null ako prefiks još nije dovoljan ili nije podržan
 */
export function detectBrand(pan: string | null | undefined): CardBrand | null {
  const digits = (pan ?? '').replace(/ /g, '');
  if (!/^\d+$/.test(digits)) {
    return null;
  }
  if (digits.startsWith('9891')) {
    return 'DINACARD';
  }
  if (digits.startsWith('4')) {
    return 'VISA';
  }
  if (digits.length >= 2) {
    const first2 = Number(digits.substring(0, 2));
    if (first2 >= 51 && first2 <= 55) {
      return 'MASTERCARD';
    }
  }
  if (digits.length >= 4) {
    const first4 = Number(digits.substring(0, 4));
    if (first4 >= 2221 && first4 <= 2720) {
      return 'MASTERCARD';
    }
  }
  return null;
}
