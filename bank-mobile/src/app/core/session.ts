import { computed, Injectable, signal } from '@angular/core';

const KEY = 'bank-mobile.session';

export interface Session {
  token: string;
  expiresAt: string;
  fullName: string;
}

/**
 * Prijava klijenta banke. Čuva se u sessionStorage (briše se zatvaranjem aplikacije), kao u
 * mBanking aplikacijama; istekla prijava se ne koristi.
 */
@Injectable({ providedIn: 'root' })
export class SessionService {
  private readonly state = signal<Session | null>(read());

  readonly fullName = computed(() => this.state()?.fullName ?? null);

  token(): string | null {
    const s = this.state();
    if (s && Date.parse(s.expiresAt) > Date.now()) {
      return s.token;
    }
    if (s) {
      this.clear();
    }
    return null;
  }

  set(session: Session): void {
    this.state.set(session);
    try {
      sessionStorage.setItem(KEY, JSON.stringify(session));
    } catch {
      // bez storage-a prijava važi dok se stranica ne osveži
    }
  }

  clear(): void {
    this.state.set(null);
    try {
      sessionStorage.removeItem(KEY);
    } catch {
      // nema šta da se obriše
    }
  }
}

function read(): Session | null {
  try {
    const raw = sessionStorage.getItem(KEY);
    const s = raw ? (JSON.parse(raw) as Session) : null;
    return s && typeof s.token === 'string' && Date.parse(s.expiresAt) > Date.now() ? s : null;
  } catch {
    return null;
  }
}
