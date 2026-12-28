import { DatePipe, DecimalPipe } from '@angular/common';
import { Component, DestroyRef, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { Session } from '../core/api.models';
import { errorMessage, formatRemaining } from '../core/format';
import { ParkingApiService } from '../core/parking-api.service';

/** sesije se ponovo čitaju sa servera ovoliko često (npr. produženje iz drugog taba, istek) */
export const SESSIONS_REFRESH_MS = 30_000;

interface Running {
  session: Session;
  /** trenutak isteka po satu browser-a: Date.now() pri učitavanju + remainingSeconds */
  deadline: number;
}

/**
 * Aktivne parking sesije sa preostalim vremenom. Odbrojava se od {@code remainingSeconds} koje
 * je izračunao server, pa netačan sat u browser-u ne menja preostalo vreme.
 */
@Component({
  selector: 'app-active-sessions-page',
  imports: [DatePipe, DecimalPipe, RouterLink],
  templateUrl: './active-sessions-page.html',
  styleUrl: './active-sessions-page.css',
})
export class ActiveSessionsPage {
  private readonly api = inject(ParkingApiService);

  protected readonly running = signal<Running[] | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly now = signal(Date.now());

  private readonly timers: ReturnType<typeof setInterval>[] = [];

  constructor() {
    inject(DestroyRef).onDestroy(() => this.timers.forEach(clearInterval));
    this.load();
    this.timers.push(setInterval(() => this.tick(), 1000));
    this.timers.push(setInterval(() => this.load(), SESSIONS_REFRESH_MS));
  }

  protected remaining(r: Running): string {
    return formatRemaining((r.deadline - this.now()) / 1000);
  }

  protected expiringSoon(r: Running): boolean {
    return r.deadline - this.now() <= 5 * 60 * 1000;
  }

  private load(): void {
    this.api.activeSessions().subscribe({
      next: (sessions) => {
        const loadedAt = Date.now();
        this.now.set(loadedAt);
        this.error.set(null);
        this.running.set(sessions.map((s) => ({ session: s, deadline: loadedAt + s.remainingSeconds * 1000 })));
      },
      error: (e: unknown) => this.error.set(errorMessage(e)),
    });
  }

  private tick(): void {
    const now = Date.now();
    this.now.set(now);
    const list = this.running();
    if (list && list.some((r) => r.session.status !== 'GRACE' && r.deadline <= now)) {
      // istekla sesija nestaje sa liste (ostaje u istoriji); GRACE čeka ishod produženja
      this.running.set(list.filter((r) => r.session.status === 'GRACE' || r.deadline > now));
    }
  }
}
