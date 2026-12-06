import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../environments/environment';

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
  private readonly baseUrl = `${environment.pspApiUrl}/checkout`;

  get(id: string): Observable<CheckoutView> {
    return this.http.get<CheckoutView>(`${this.baseUrl}/api/${encodeURIComponent(id)}`);
  }

  choose(id: string, code: string): Observable<MethodChoice> {
    return this.http.post<MethodChoice>(
      `${this.baseUrl}/api/${encodeURIComponent(id)}/methods/${encodeURIComponent(code)}`,
      null,
    );
  }

  /** Povratak na prodavca ide preko PSP-a: on bira success/failed/error URL prema statusu. */
  returnUrl(id: string): string {
    return `${this.baseUrl}/${encodeURIComponent(id)}/return`;
  }
}
