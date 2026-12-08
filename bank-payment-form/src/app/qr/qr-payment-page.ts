import { DecimalPipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, DestroyRef, inject, signal } from '@angular/core';
import { ActivatedRoute } from '@angular/router';
import { Redirector, safeRedirectUrl } from '../payment/redirector';
import { QrApiService, QrPage } from './qr-api.service';

/** koliko često se proverava da li je QR plaćen */
export const POLL_MS = 2000;
/** posle ishoda kupac se vraća na prodavca za ovoliko sekundi */
export const REDIRECT_SECONDS = 3;

const RESULT_MESSAGES: Record<string, string> = {
  RESERVED: 'Plaćanje je uspešno',
  DECLINED: 'Plaćanje je odbijeno',
  ERROR: 'Došlo je do greške pri obradi plaćanja',
  EXPIRED: 'Rok za plaćanje je istekao',
};

type State = 'loading' | 'waiting' | 'result' | 'unavailable';

/**
 * Plaćanje IPS QR kodom (/qr/:paymentId): prikazuje QR kod koji kupac skenira mobilnom
 * aplikacijom banke. Stranica ne plaća ništa: proverava stanje kod banke i, kad plaćanje ima
 * ishod, vraća kupca na prodavca (preko PSP-a). Iznos i primalac su samo tekst.
 */
@Component({
  selector: 'app-qr-payment-page',
  imports: [DecimalPipe],
  templateUrl: './qr-payment-page.html',
  styleUrl: './qr-payment-page.css',
})
export class QrPaymentPage {
  private readonly api = inject(QrApiService);
  private readonly redirector = inject(Redirector);

  protected readonly state = signal<State>('loading');
  protected readonly page = signal<QrPage | null>(null);
  protected readonly message = signal('');
  protected readonly redirectIn = signal(REDIRECT_SECONDS);
  protected readonly redirectUrl = signal<string | null>(null);
  protected readonly remainingSeconds = signal(0);
  protected readonly remainingLabel = computed(() => {
    const total = this.remainingSeconds();
    return `${String(Math.floor(total / 60)).padStart(2, '0')}:${String(total % 60).padStart(2, '0')}`;
  });

  private readonly paymentId: string;
  private pollTimer: ReturnType<typeof setTimeout> | null = null;
  private clockTimer: ReturnType<typeof setInterval> | null = null;

  constructor() {
    inject(DestroyRef).onDestroy(() => this.stopTimers());
    this.paymentId = inject(ActivatedRoute).snapshot.paramMap.get('paymentId') ?? '';
    this.poll();
  }

  private poll(): void {
    this.api.get(this.paymentId).subscribe({
      next: (page) => this.show(page),
      error: (e: HttpErrorResponse) => {
        if (e.status === 404 || e.status === 400) {
          this.stopTimers();
          this.message.set('Plaćanje ne postoji');
          this.state.set('unavailable');
        } else if (this.state() === 'loading') {
          this.message.set('Banka trenutno nije dostupna');
          this.state.set('unavailable');
          this.schedule(); // kad banka proradi, stranica nastavlja
        } else {
          this.schedule();
        }
      },
    });
  }

  private show(page: QrPage): void {
    this.page.set(page);
    if (page.status === 'PENDING') {
      this.state.set('waiting');
      this.startClock(page.expiresAt);
      this.schedule();
      return;
    }
    this.stopTimers();
    this.message.set(RESULT_MESSAGES[page.status] ?? 'Plaćanje je završeno');
    this.state.set('result');
    const url = safeRedirectUrl(page.redirectUrl);
    this.redirectUrl.set(url);
    if (url) {
      this.redirectIn.set(REDIRECT_SECONDS);
      this.clockTimer = setInterval(() => {
        const left = this.redirectIn() - 1;
        this.redirectIn.set(left);
        if (left <= 0) {
          this.leave(url);
        }
      }, 1000);
    }
  }

  protected continueNow(event: Event): void {
    event.preventDefault();
    const url = this.redirectUrl();
    if (url) {
      this.leave(url);
    }
  }

  private leave(url: string): void {
    this.stopTimers();
    this.redirector.go(url);
  }

  private schedule(): void {
    this.pollTimer = setTimeout(() => this.poll(), POLL_MS);
  }

  private startClock(expiresAt: string): void {
    const deadline = Date.parse(expiresAt);
    const tick = () => this.remainingSeconds.set(Math.max(0, Math.ceil((deadline - Date.now()) / 1000)));
    tick();
    if (this.clockTimer === null) {
      this.clockTimer = setInterval(tick, 1000);
    }
  }

  private stopTimers(): void {
    if (this.pollTimer !== null) {
      clearTimeout(this.pollTimer);
      this.pollTimer = null;
    }
    if (this.clockTimer !== null) {
      clearInterval(this.clockTimer);
      this.clockTimer = null;
    }
  }
}
