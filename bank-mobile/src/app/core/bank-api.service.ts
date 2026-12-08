import { HttpClient, HttpErrorResponse, HttpHeaders } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable, throwError } from 'rxjs';
import { AppConfig } from '../config/app-config';
import { SessionService } from './session';

export interface LoginResponse {
  token: string;
  expiresAt: string;
  fullName: string;
}

export interface Account {
  fullName: string;
  accountNumber: string;
  balance: number;
  reserved: number;
  available: number;
  currency: string;
}

/** Skenirani QR kod: šta će se platiti (banka ga je proverila po IPS pravilima). */
export interface QrPreview {
  paymentId: string;
  recipientName: string;
  recipientAccount: string;
  amountRsd: number;
  originalAmount: number;
  originalCurrency: string;
  paymentCode: string;
  purpose: string | null;
  reference: string | null;
  expiresAt: string;
  payerAccount: string;
  availableBalance: number;
}

export interface QrPayResult {
  paymentId: string;
  status: 'RESERVED' | 'DECLINED' | 'ERROR' | 'PENDING' | 'EXPIRED';
  message: string;
  amountRsd: number;
  globalTransactionId: string | null;
}

/** API mobilnog bankarstva ({@code /bank/mobile/**}); token prijavljenog klijenta ide u zaglavlje. */
@Injectable({ providedIn: 'root' })
export class BankApiService {
  private readonly http = inject(HttpClient);
  private readonly config = inject(AppConfig);
  private readonly session = inject(SessionService);

  login(username: string, password: string): Observable<LoginResponse> {
    return this.post<LoginResponse>('/login', { username, password });
  }

  account(): Observable<Account> {
    const base = this.base();
    return base ? this.http.get<Account>(base + '/account', { headers: this.auth() }) : notConfigured();
  }

  preview(payload: string): Observable<QrPreview> {
    return this.post<QrPreview>('/qr/preview', { payload });
  }

  pay(paymentId: string): Observable<QrPayResult> {
    return this.post<QrPayResult>('/qr/pay', { paymentId });
  }

  private post<T>(path: string, body: unknown): Observable<T> {
    const base = this.base();
    return base ? this.http.post<T>(base + path, body, { headers: this.auth() }) : notConfigured();
  }

  private auth(): HttpHeaders {
    const token = this.session.token();
    return token ? new HttpHeaders({ Authorization: `Bearer ${token}` }) : new HttpHeaders();
  }

  private base(): string | null {
    const api = this.config.bankApiUrl;
    return api ? `${api}/bank/mobile` : null;
  }
}

/** Poruka za korisnika iz greške banke (ApiError). */
export function errorMessage(error: unknown): string {
  if (error instanceof HttpErrorResponse) {
    if (error.status === 0) {
      return 'Banka trenutno nije dostupna. Proverite vezu i pokušajte ponovo.';
    }
    const body = error.error as { message?: unknown } | null;
    if (body && typeof body.message === 'string') {
      return body.message;
    }
  }
  return 'Došlo je do greške. Pokušajte ponovo.';
}

function notConfigured(): Observable<never> {
  return throwError(() => new HttpErrorResponse({ status: 0, statusText: 'Adresa banke nije podešena (config.json)' }));
}
