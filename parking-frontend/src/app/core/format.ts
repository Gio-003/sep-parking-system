import { HttpErrorResponse } from '@angular/common/http';
import { ApiError } from './api.models';

/** 30 → "30 min", 60 → "1 h", 90 → "1 h 30 min" */
export function formatDuration(minutes: number): string {
  const h = Math.floor(minutes / 60);
  const m = minutes % 60;
  if (h === 0) {
    return `${m} min`;
  }
  return m === 0 ? `${h} h` : `${h} h ${m} min`;
}

/** Preostalo vreme: 3725 → "1:02:05", 125 → "02:05" */
export function formatRemaining(totalSeconds: number): string {
  const s = Math.max(0, Math.floor(totalSeconds));
  const h = Math.floor(s / 3600);
  const m = Math.floor((s % 3600) / 60);
  const sec = s % 60;
  const mm = String(m).padStart(2, '0');
  const ss = String(sec).padStart(2, '0');
  return h > 0 ? `${h}:${mm}:${ss}` : `${mm}:${ss}`;
}

/** "07:00:00" → "07:00" */
export function shortTime(time: string): string {
  return time.slice(0, 5);
}

/** Poruka za korisnika iz greške API-ja; za mrežnu grešku i 5xx bez poruke opšti tekst. */
export function errorMessage(error: unknown, fallback = 'Došlo je do greške. Pokušajte ponovo.'): string {
  if (error instanceof HttpErrorResponse) {
    if (error.status === 0) {
      return 'Parking servis trenutno nije dostupan. Proverite vezu i pokušajte ponovo.';
    }
    const body = error.error as ApiError | null;
    if (body && typeof body === 'object' && typeof body.message === 'string') {
      const fields = body.fieldErrors ?? [];
      return fields.length > 0 ? fields.map((f) => f.message).join(' ') : body.message;
    }
  }
  return fallback;
}
