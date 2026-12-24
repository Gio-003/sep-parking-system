import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable, throwError } from 'rxjs';
import { AppConfig } from '../config/app-config';

export type TransactionStatus = 'INITIATED' | 'REDIRECTED' | 'SUCCESS' | 'FAILED' | 'ERROR' | 'EXPIRED';

export interface OfferedMethod {
  code: string;
  name: string;
}

/** Odgovor GET /checkout/api/{id} (CheckoutView). */
export interface CheckoutView {
  pspTransactionId: string;
  merchantName: string;
  amount: number;
  currency: string;
  status: TransactionStatus;
  expiresAt: string;
  paymentMethod: string | null;
  /** samo u REDIRECTED */
  paymentUrl: string | null;
  /** prazna kad izbor više nije moguć */
  methods: OfferedMethod[];
}

/** Odgovor POST /checkout/api/{id}/methods/{code}. */
export interface MethodChoice {
  paymentMethod: string;
  paymentUrl: string;
}

/** Telo greške PSP-a (ApiError). */
export interface PspApiError {
  status: number;
  error: string;
  message: string;
}

/** Pozivi ka psp-backend-u. Stranica je javna (bez prijave) i ništa ne čuva u browser-u. */
@Injectable({ providedIn: 'root' })
export class CheckoutApiService {
  private readonly http = inject(HttpClient);
  private readonly config = inject(AppConfig);

  get(id: string): Observable<CheckoutView> {
    const base = this.baseUrl();
    return base
      ? this.http.get<CheckoutView>(`${base}/api/${encodeURIComponent(id)}`)
      : notConfigured();
  }

  choose(id: string, code: string): Observable<MethodChoice> {
    const base = this.baseUrl();
    return base
      ? this.http.post<MethodChoice>(
          `${base}/api/${encodeURIComponent(id)}/methods/${encodeURIComponent(code)}`,
          null,
        )
      : notConfigured();
  }

  /**
   * Povratak na prodavca ide preko PSP-a: on bira success/failed/error URL prema statusu.
   * null bez config.json.
   */
  returnUrl(id: string): string | null {
    const base = this.baseUrl();
    return base ? `${base}/${encodeURIComponent(id)}/return` : null;
  }

  private baseUrl(): string | null {
    const api = this.config.pspApiUrl;
    return api ? `${api}/checkout` : null;
  }
}

/** Bez config.json: isto kao nedostupan PSP (status 0), bez slanja zahteva. */
function notConfigured(): Observable<never> {
  return throwError(
    () => new HttpErrorResponse({ status: 0, statusText: 'Adresa PSP-a nije podešena (config.json)' }),
  );
}
