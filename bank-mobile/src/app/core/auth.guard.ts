import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { SessionService } from './session';

/** Ekrani za prijavljenog klijenta; ostali idu na prijavu. */
export const authGuard: CanActivateFn = () =>
  inject(SessionService).token() ? true : inject(Router).createUrlTree(['/prijava']);
