import { HttpErrorResponse } from '@angular/common/http';
import { errorMessage, formatDuration } from './format';

describe('format', () => {
  it('trajanje', () => {
    expect(formatDuration(30)).toBe('30 min');
    expect(formatDuration(60)).toBe('1 h');
    expect(formatDuration(90)).toBe('1 h 30 min');
    expect(formatDuration(720)).toBe('12 h');
  });

  it('poruka iz ApiError tela, polja i mrežne greške', () => {
    expect(errorMessage(new HttpErrorResponse({ status: 409, error: { message: 'Cena se promenila' } }))).toBe(
      'Cena se promenila',
    );
    expect(
      errorMessage(
        new HttpErrorResponse({
          status: 400,
          error: { message: 'Neispravni podaci', fieldErrors: [{ field: 'email', message: 'Neispravna email adresa' }] },
        }),
      ),
    ).toBe('Neispravna email adresa');
    expect(errorMessage(new HttpErrorResponse({ status: 0 }))).toContain('nije dostupan');
    expect(errorMessage(new Error('x'), 'opšta')).toBe('opšta');
  });
});
