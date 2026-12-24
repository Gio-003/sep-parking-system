import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable, throwError } from 'rxjs';
import { AppConfig } from '../config/app-config';

/** Odgovor GET /bank/pay/{paymentId}. */
export interface PaymentForm {
  paymentId: string;
  amount: number;
  currency: string;
  merchantName: string;
  expiresAt: string;
}

/** Telo POST /bank/pay/{paymentId}. Iznos se namerno ne šalje. */
export interface CardPaymentRequest {
  pan: string;
  securityCode: string;
  cardHolderName: string;
  expiry: string;
}

export type PaymentStatus = 'PENDING' | 'RESERVED' | 'DECLINED' | 'ERROR' | 'EXPIRED';

export interface CardPaymentResponse {
  paymentId: string;
  status: PaymentStatus;
  message: string;
  redirectUrl: string;
}

/** Telo greške banke (ApiError). Nikad ne sadrži vrednosti koje je korisnik uneo. */
export interface BankApiError {
  status: number;
  error: string;
  message: string;
  fieldErrors: { field: string; message: string }[];
  redirectUrl: string | null;
}

/**
 * Pozivi ka acquirer-bank. Podaci kartice idu samo u telo POST zahteva:
 * nikad u URL, localStorage ili console.
 */
@Injectable({ providedIn: 'root' })
export class PaymentApiService {
  private readonly http = inject(HttpClient);
  private readonly config = inject(AppConfig);

  getForm(paymentId: string): Observable<PaymentForm> {
    const url = this.url(paymentId);
    return url ? this.http.get<PaymentForm>(url) : notConfigured();
  }

  pay(paymentId: string, card: CardPaymentRequest): Observable<CardPaymentResponse> {
    const url = this.url(paymentId);
    return url ? this.http.post<CardPaymentResponse>(url, card) : notConfigured();
  }

  private url(paymentId: string): string | null {
    const base = this.config.bankApiUrl;
    return base ? `${base}/bank/pay/${encodeURIComponent(paymentId)}` : null;
  }
}

/** Bez config.json: isto kao nedostupna banka (status 0), bez slanja zahteva. */
function notConfigured(): Observable<never> {
  return throwError(
    () => new HttpErrorResponse({ status: 0, statusText: 'Adresa banke nije podešena (config.json)' }),
  );
}
