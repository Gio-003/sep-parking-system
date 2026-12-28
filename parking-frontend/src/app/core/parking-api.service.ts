import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable, throwError } from 'rxjs';
import { AppConfig } from '../config/app-config';
import {
  Extension,
  ExtensionQuote,
  Order,
  PaymentCheck,
  Session,
  SessionDetail,
  TokenResponse,
  User,
  Vehicle,
  Zone,
  ZoneQuote,
} from './api.models';

export interface CreateOrder {
  zoneId: number;
  vehicleId: number;
  durationMinutes: number;
  /** cena koju je korisnik video; server iznos računa sam i samo proverava da se nije promenio */
  expectedAmount: number;
}

/** Pozivi ka parking-backend-u. Token dodaje {@link authInterceptor}. */
@Injectable({ providedIn: 'root' })
export class ParkingApiService {
  private readonly http = inject(HttpClient);
  private readonly config = inject(AppConfig);

  // --- nalog ---

  register(email: string, fullName: string, password: string): Observable<TokenResponse> {
    return this.post<TokenResponse>('/api/auth/register', { email, fullName, password });
  }

  login(email: string, password: string): Observable<TokenResponse> {
    return this.post<TokenResponse>('/api/auth/login', { email, password });
  }

  profile(): Observable<User> {
    return this.get<User>('/api/profile');
  }

  updateProfile(notifyBeforeMinutes: number): Observable<User> {
    return this.request<User>('PUT', '/api/profile', { notifyBeforeMinutes });
  }

  // --- zone ---

  zones(): Observable<Zone[]> {
    return this.get<Zone[]>('/api/zones');
  }

  quote(zoneId: number): Observable<ZoneQuote> {
    return this.get<ZoneQuote>(`/api/zones/${zoneId}/quote`);
  }

  // --- vozila ---

  vehicles(): Observable<Vehicle[]> {
    return this.get<Vehicle[]>('/api/vehicles');
  }

  addVehicle(registration: string, label: string | null): Observable<Vehicle> {
    return this.post<Vehicle>('/api/vehicles', { registration, label });
  }

  removeVehicle(id: number): Observable<void> {
    return this.request<void>('DELETE', `/api/vehicles/${id}`);
  }

  // --- porudžbine i sesije ---

  createOrder(order: CreateOrder): Observable<Order> {
    return this.post<Order>('/api/orders', order);
  }

  orders(): Observable<Order[]> {
    return this.get<Order[]>('/api/orders');
  }

  order(merchantOrderId: string): Observable<Order> {
    return this.get<Order>(`/api/orders/${encodeURIComponent(merchantOrderId)}`);
  }

  activeSessions(): Observable<Session[]> {
    return this.get<Session[]>('/api/sessions/active');
  }

  sessions(): Observable<Session[]> {
    return this.get<Session[]>('/api/sessions');
  }

  session(id: number): Observable<SessionDetail> {
    return this.get<SessionDetail>(`/api/sessions/${id}`);
  }

  /** PSP po GLOBAL_TRANSACTION_ID-u potvrđuje (ili ne) plaćanje sesije. */
  paymentCheck(id: number): Observable<PaymentCheck> {
    return this.get<PaymentCheck>(`/api/sessions/${id}/payment-check`);
  }

  extensionQuote(id: number): Observable<ExtensionQuote> {
    return this.get<ExtensionQuote>(`/api/sessions/${id}/extension-quote`);
  }

  startExtension(id: number, durationMinutes: number, expectedAmount: number): Observable<Extension> {
    return this.post<Extension>(`/api/sessions/${id}/extensions`, { durationMinutes, expectedAmount });
  }

  private get<T>(path: string): Observable<T> {
    return this.request<T>('GET', path);
  }

  private post<T>(path: string, body: unknown): Observable<T> {
    return this.request<T>('POST', path, body);
  }

  private request<T>(method: string, path: string, body?: unknown): Observable<T> {
    const base = this.config.parkingApiUrl;
    return base ? this.http.request<T>(method, base + path, { body }) : notConfigured();
  }
}

/** Bez config.json: isto kao nedostupan servis (status 0), bez slanja zahteva. */
function notConfigured(): Observable<never> {
  return throwError(
    () =>
      new HttpErrorResponse({ status: 0, statusText: 'Adresa parking servisa nije podešena (config.json)' }),
  );
}
