import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable, throwError } from 'rxjs';
import { AppConfig } from '../config/app-config';
import {
  Order,
  Session,
  TokenResponse,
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
    const base = this.config.parkingApiUrl;
    return base ? this.http.delete<void>(`${base}/api/vehicles/${id}`) : notConfigured();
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

  private get<T>(path: string): Observable<T> {
    const base = this.config.parkingApiUrl;
    return base ? this.http.get<T>(base + path) : notConfigured();
  }

  private post<T>(path: string, body: unknown): Observable<T> {
    const base = this.config.parkingApiUrl;
    return base ? this.http.post<T>(base + path, body) : notConfigured();
  }
}

/** Bez config.json: isto kao nedostupan servis (status 0), bez slanja zahteva. */
function notConfigured(): Observable<never> {
  return throwError(
    () =>
      new HttpErrorResponse({ status: 0, statusText: 'Adresa parking servisa nije podešena (config.json)' }),
  );
}
