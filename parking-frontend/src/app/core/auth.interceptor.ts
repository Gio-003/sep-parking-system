import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { Router } from '@angular/router';
import { catchError, throwError } from 'rxjs';
import { AppConfig } from '../config/app-config';
import { AuthService } from './auth.service';

/**
 * Dodaje {@code Authorization: Bearer} samo na zahteve ka parking-backend-u (nikad ka drugim
 * adresama). Na 401 za zaštićen poziv odjavljuje korisnika i vodi ga na prijavu, sa povratkom na
 * stranicu na kojoj je bio.
 */
export const authInterceptor: HttpInterceptorFn = (req, next) => {
  const config = inject(AppConfig);
  const auth = inject(AuthService);
  const router = inject(Router);
  const api = config.parkingApiUrl;
  if (!api || !req.url.startsWith(api + '/')) {
    return next(req);
  }
  const token = auth.token();
  const authorized = token ? req.clone({ setHeaders: { Authorization: `Bearer ${token}` } }) : req;
  const isAuthCall = req.url.startsWith(api + '/api/auth/login') || req.url.startsWith(api + '/api/auth/register');
  return next(authorized).pipe(
    catchError((error: unknown) => {
      if (error instanceof HttpErrorResponse && error.status === 401 && !isAuthCall) {
        auth.logout();
        router.navigate(['/prijava'], { queryParams: { povratak: router.url } });
      }
      return throwError(() => error);
    }),
  );
};
