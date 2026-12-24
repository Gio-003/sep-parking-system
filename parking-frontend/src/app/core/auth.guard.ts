import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { AuthService } from './auth.service';

/** Stranice za prijavljene; ostali idu na prijavu, sa povratkom na traženu adresu. */
export const authGuard: CanActivateFn = (_route, state) => {
  const auth = inject(AuthService);
  if (auth.token()) {
    return true;
  }
  return inject(Router).createUrlTree(['/prijava'], { queryParams: { povratak: state.url } });
};

/** Prijava i registracija samo za neprijavljene. */
export const guestGuard: CanActivateFn = () => {
  const auth = inject(AuthService);
  return auth.token() ? inject(Router).createUrlTree(['/sesije']) : true;
};

/** Povratak posle prijave samo na unutrašnju putanju (ne na tuđi sajt). */
export function safeReturnUrl(value: string | null | undefined): string {
  if (!value || !value.startsWith('/') || value.startsWith('//') || value.startsWith('/\\')) {
    return '/sesije';
  }
  return value;
}
