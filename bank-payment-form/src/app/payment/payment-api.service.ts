import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../environments/environment';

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
  private readonly baseUrl = `${environment.bankApiUrl}/bank/pay`;

  getForm(paymentId: string): Observable<PaymentForm> {
    return this.http.get<PaymentForm>(`${this.baseUrl}/${encodeURIComponent(paymentId)}`);
  }

  pay(paymentId: string, card: CardPaymentRequest): Observable<CardPaymentResponse> {
    return this.http.post<CardPaymentResponse>(
      `${this.baseUrl}/${encodeURIComponent(paymentId)}`,
      card,
    );
  }
}
