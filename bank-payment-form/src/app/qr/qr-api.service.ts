import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable, throwError } from 'rxjs';
import { AppConfig } from '../config/app-config';
import { PaymentStatus } from '../payment/payment-api.service';

/** Odgovor GET /bank/qr/{paymentId}. */
export interface QrPage {
  paymentId: string;
  merchantName: string;
  merchantAccount: string;
  amount: number;
  currency: string;
  amountRsd: number;
  exchangeRate: number;
  /** sadržaj IPS QR koda; null kad više ne može da se plati */
  payload: string | null;
  /** PNG kao data URI; null kad više ne može da se plati */
  qrImage: string | null;
  expiresAt: string;
  status: PaymentStatus;
  /** povratak na PSP kad plaćanje ima ishod */
  redirectUrl: string | null;
}

/** Stranica sa IPS QR kodom: samo čita stanje plaćanja (plaća se u mobilnoj aplikaciji banke). */
@Injectable({ providedIn: 'root' })
export class QrApiService {
  private readonly http = inject(HttpClient);
  private readonly config = inject(AppConfig);

  get(paymentId: string): Observable<QrPage> {
    const base = this.config.bankApiUrl;
    return base
      ? this.http.get<QrPage>(`${base}/bank/qr/${encodeURIComponent(paymentId)}`)
      : throwError(() => new HttpErrorResponse({ status: 0, statusText: 'Adresa banke nije podešena (config.json)' }));
  }
}
