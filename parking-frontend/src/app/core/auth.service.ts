import { computed, inject, Injectable, signal } from '@angular/core';
import { Observable, tap } from 'rxjs';
import { TokenResponse, User } from './api.models';
import { ParkingApiService } from './parking-api.service';

const STORAGE_KEY = 'parking.auth';

interface StoredAuth {
  token: string;
  expiresAt: string;
  user: User;
}

/**
 * Prijavljeni korisnik. Token se čuva u sessionStorage (samo taj tab, briše se zatvaranjem),
 * pa preživi povratak sa PSP-a u istom tabu, a ne ostaje u browser-u posle zatvaranja.
 * Istekao token se ne koristi.
 */
@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly api = inject(ParkingApiService);
  private readonly state = signal<StoredAuth | null>(readStored());

  readonly user = computed(() => this.state()?.user ?? null);
  readonly loggedIn = computed(() => this.state() !== null);

  /** Važeći token ili null (istekao se odmah briše). */
  token(): string | null {
    const s = this.state();
    if (!s) {
      return null;
    }
    if (Date.parse(s.expiresAt) <= Date.now()) {
      this.logout();
      return null;
    }
    return s.token;
  }

  login(email: string, password: string): Observable<TokenResponse> {
    return this.api.login(email.trim(), password).pipe(tap((r) => this.store(r)));
  }

  register(email: string, fullName: string, password: string): Observable<TokenResponse> {
    return this.api.register(email.trim(), fullName.trim(), password).pipe(tap((r) => this.store(r)));
  }

  logout(): void {
    this.state.set(null);
    try {
      sessionStorage.removeItem(STORAGE_KEY);
    } catch {
      // storage nedostupan (privatni režim): stanje je ionako samo u memoriji
    }
  }

  private store(r: TokenResponse): void {
    const value: StoredAuth = { token: r.accessToken, expiresAt: r.expiresAt, user: r.user };
    this.state.set(value);
    try {
      sessionStorage.setItem(STORAGE_KEY, JSON.stringify(value));
    } catch {
      // bez storage-a prijava važi dok se stranica ne osveži
    }
  }
}

function readStored(): StoredAuth | null {
  try {
    const raw = sessionStorage.getItem(STORAGE_KEY);
    if (!raw) {
      return null;
    }
    const parsed = JSON.parse(raw) as Partial<StoredAuth>;
    if (
      typeof parsed.token !== 'string' ||
      typeof parsed.expiresAt !== 'string' ||
      !parsed.user ||
      Date.parse(parsed.expiresAt) <= Date.now()
    ) {
      sessionStorage.removeItem(STORAGE_KEY);
      return null;
    }
    return parsed as StoredAuth;
  } catch {
    return null;
  }
}
