import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { firstValueFrom } from 'rxjs';

/** Sadržaj config.json: adresa acquirer-bank servisa (HTTPS port za formu). */
export interface FormConfig {
  bankApiUrl: string;
}

/**
 * Adresa API-ja kao origin sa opcionom putanjom: samo http(s), bez kredencijala, query-ja i
 * fragmenta; završna kosa crta se skida. Inače null.
 */
export function normalizeApiUrl(value: unknown): string | null {
  if (typeof value !== 'string' || value.trim() === '') {
    return null;
  }
  let url: URL;
  try {
    url = new URL(value.trim());
  } catch {
    return null;
  }
  if (url.protocol !== 'http:' && url.protocol !== 'https:') {
    return null;
  }
  if (url.username || url.password || url.search || url.hash) {
    return null;
  }
  return (url.origin + url.pathname).replace(/\/+$/, '');
}

/**
 * Podešavanja koja se čitaju pri startu iz config.json (u Docker-u ga nginx piše iz env-a),
 * pa isti build radi sa bilo kojom adresom banke. Bez ispravnog config.json adresa je null i
 * stranica prikazuje da banka nije dostupna.
 */
@Injectable({ providedIn: 'root' })
export class AppConfig {
  private readonly http = inject(HttpClient);
  private apiUrl: string | null = null;

  /** Adresa banke, ili null ako config.json nije učitan ili nije ispravan. */
  get bankApiUrl(): string | null {
    return this.apiUrl;
  }

  /** Učitava config.json; nikad ne baca, da aplikacija ipak prikaže poruku o grešci. */
  async load(): Promise<void> {
    try {
      this.apply(await firstValueFrom(this.http.get<unknown>('config.json')));
    } catch {
      this.apiUrl = null;
    }
  }

  /** Primenjuje sadržaj config.json; false ako nije ispravan. */
  apply(raw: unknown): boolean {
    const value = raw && typeof raw === 'object' ? (raw as Partial<FormConfig>).bankApiUrl : undefined;
    this.apiUrl = normalizeApiUrl(value);
    return this.apiUrl !== null;
  }
}
