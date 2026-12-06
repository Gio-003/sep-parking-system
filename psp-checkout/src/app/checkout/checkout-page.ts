import { DecimalPipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, DestroyRef, inject, signal } from '@angular/core';
import { ActivatedRoute } from '@angular/router';
import {
  CheckoutApiService,
  CheckoutView,
  MethodChoice,
  PspApiError,
  TransactionStatus,
} from './checkout-api.service';
import { Redirector, safeRedirectUrl } from './redirector';

/**
 * loading: čeka GET; choose: izbor metode; choosing: POST u toku (dugmad zaključana);
 * leaving: preusmerenje na formu servisa; inProgress: metoda je već izabrana (npr. kupac se
 * vratio dugmetom Nazad); closed: poruka bez izbora (završeno, isteklo, greška).
 */
type State = 'loading' | 'choose' | 'choosing' | 'leaving' | 'inProgress' | 'closed';

interface ClosedView {
  message: string;
  detail: string | null;
  /** povratak na prodavca preko PSP-a; null kad transakcija ne postoji */
  returnUrl: string | null;
}

export const MSG_EXPIRED = 'Rok za plaćanje je istekao';
export const MSG_UNAVAILABLE = 'Servis za plaćanje trenutno nije dostupan, pokušajte ponovo';
export const MSG_METHOD_FAILED = 'Plaćanje ovim načinom trenutno nije moguće';

const FINAL_MESSAGES: Partial<Record<TransactionStatus, string>> = {
  SUCCESS: 'Plaćanje je uspešno',
  FAILED: 'Plaćanje nije uspelo',
  ERROR: 'Došlo je do greške pri plaćanju',
  EXPIRED: MSG_EXPIRED,
};

/**
 * Stranica za izbor načina plaćanja (/checkout/:pspTransactionId).
 * <p>
 * Iznos i prodavac su samo tekst. Do {@code expiresAt} teče odbrojavanje; kad istekne, stranica
 * prelazi na poruku bez slanja zahteva. Posle izbora dugmad ostaju zaključana; preusmerava se
 * samo na http(s) {@code paymentUrl}. Ništa se ne upisuje u localStorage/sessionStorage.
 */
@Component({
  selector: 'app-checkout-page',
  imports: [DecimalPipe],
  templateUrl: './checkout-page.html',
  styleUrl: './checkout-page.css',
})
export class CheckoutPage {
  private readonly route = inject(ActivatedRoute);
  private readonly api = inject(CheckoutApiService);
  private readonly redirector = inject(Redirector);

  protected readonly state = signal<State>('loading');
  protected readonly view = signal<CheckoutView | null>(null);
  protected readonly closed = signal<ClosedView | null>(null);
  /** metoda čiji je izbor poslat (za oznaku na dugmetu) */
  protected readonly chosen = signal<string | null>(null);
  /** bezbedan paymentUrl za "Nastavi" (leaving i inProgress) */
  protected readonly continueUrl = signal<string | null>(null);
  /** poruka posle neuspelog izbora kad se može pokušati ponovo (400, 503, mreža) */
  protected readonly error = signal<string | null>(null);
  /** sekunde do expiresAt */
  protected readonly remainingSeconds = signal(0);

  protected readonly remainingLabel = computed(() => {
    const total = this.remainingSeconds();
    const minutes = Math.floor(total / 60);
    const seconds = total % 60;
    return `${String(minutes).padStart(2, '0')}:${String(seconds).padStart(2, '0')}`;
  });

  protected readonly returnUrl: string | null;
  private readonly id: string;
  private expiryTimer: ReturnType<typeof setInterval> | null = null;

  constructor() {
    inject(DestroyRef).onDestroy(() => this.stopExpiryTimer());
    this.id = this.route.snapshot.paramMap.get('pspTransactionId') ?? '';
    this.returnUrl = this.api.returnUrl(this.id);
    this.load();
  }

  // --- učitavanje ---

  private load(): void {
    this.api.get(this.id).subscribe({
      next: (view) => this.show(view),
      error: (error: HttpErrorResponse) => this.onLoadError(error),
    });
  }

  private show(view: CheckoutView): void {
    this.view.set(view);
    const finalMessage = FINAL_MESSAGES[view.status];
    if (finalMessage) {
      this.close({ message: finalMessage, detail: null, returnUrl: this.returnUrl });
      return;
    }
    if (view.status === 'REDIRECTED') {
      // bez automatskog preusmerenja: dugme Nazad sa forme ne sme da vraća kupca napred
      this.continueUrl.set(safeRedirectUrl(view.paymentUrl));
      this.state.set('inProgress');
      return;
    }
    if (view.methods.length === 0) {
      this.close({
        message: 'Nijedan način plaćanja trenutno nije dostupan',
        detail: 'Vratite se na prodavca i pokušajte kasnije.',
        returnUrl: this.returnUrl,
      });
      return;
    }
    this.state.set('choose');
    this.startExpiryTimer(view.expiresAt);
  }

  private onLoadError(error: HttpErrorResponse): void {
    if (error.status === 404) {
      this.close({
        message: this.serverMessage(error) ?? 'Plaćanje ne postoji',
        detail: 'Vratite se na prodavca i pokrenite plaćanje ponovo.',
        returnUrl: null,
      });
    } else if (error.status === 400) {
      this.close({
        message: 'Neispravan link za plaćanje',
        detail: 'Vratite se na prodavca i pokrenite plaćanje ponovo.',
        returnUrl: null,
      });
    } else {
      this.close({
        message: 'Servis za plaćanje trenutno nije dostupan',
        detail: 'Pokušajte ponovo za nekoliko minuta.',
        returnUrl: null,
      });
    }
  }

  // --- rok ---

  private startExpiryTimer(expiresAt: string): void {
    const deadline = Date.parse(expiresAt);
    const tick = () => {
      const ms = deadline - Date.now();
      this.remainingSeconds.set(Math.max(0, Math.ceil(ms / 1000)));
      if (ms <= 0) {
        this.stopExpiryTimer();
        // dok izbor čeka odgovor, ishod određuje PSP
        if (this.state() === 'choose') {
          this.close({ message: MSG_EXPIRED, detail: null, returnUrl: this.returnUrl });
        }
      }
    };
    tick();
    if (this.state() === 'choose') {
      this.expiryTimer = setInterval(tick, 1000);
    }
  }

  private stopExpiryTimer(): void {
    if (this.expiryTimer !== null) {
      clearInterval(this.expiryTimer);
      this.expiryTimer = null;
    }
  }

  // --- izbor ---

  protected choose(code: string): void {
    // zaključavanje: dok jedan izbor traje (i posle uspeha) ostali klikovi se ignorišu
    if (this.state() !== 'choose') {
      return;
    }
    this.error.set(null);
    this.chosen.set(code);
    this.state.set('choosing');
    this.api.choose(this.id, code).subscribe({
      next: (choice) => this.leave(choice),
      error: (error: HttpErrorResponse) => this.onChooseError(error),
    });
  }

  private leave(choice: MethodChoice): void {
    this.stopExpiryTimer();
    const url = safeRedirectUrl(choice.paymentUrl);
    if (!url) {
      this.close({ message: MSG_METHOD_FAILED, detail: null, returnUrl: this.returnUrl });
      return;
    }
    this.continueUrl.set(url);
    this.state.set('leaving');
    this.redirector.go(url);
  }

  private onChooseError(error: HttpErrorResponse): void {
    switch (error.status) {
      case 409: // druga metoda je već izabrana ili je plaćanje završeno
      case 502: // servis je odbio plaćanje, transakcija je u ERROR
        this.close({
          message: this.serverMessage(error) ?? MSG_METHOD_FAILED,
          detail: null,
          returnUrl: this.returnUrl,
        });
        return;
      case 410:
        this.close({ message: MSG_EXPIRED, detail: null, returnUrl: this.returnUrl });
        return;
      case 404:
        this.close({ message: 'Plaćanje ne postoji', detail: null, returnUrl: null });
        return;
      case 400: // metoda više nije ponuđena; druga možda jeste
        this.retryable(this.serverMessage(error) ?? 'Način plaćanja nije dostupan');
        return;
      default: // 503, ostale 5xx i greška mreže: izbor je poništen, može ponovo
        this.retryable(error.status === 503 ? (this.serverMessage(error) ?? MSG_UNAVAILABLE) : MSG_UNAVAILABLE);
    }
  }

  private retryable(message: string): void {
    this.chosen.set(null);
    if (this.expired()) {
      this.close({ message: MSG_EXPIRED, detail: null, returnUrl: this.returnUrl });
      return;
    }
    this.error.set(message);
    this.state.set('choose');
  }

  protected continueNow(event: Event): void {
    event.preventDefault();
    const url = this.continueUrl();
    if (url) {
      this.redirector.go(url);
    }
  }

  // --- pomoćno ---

  private expired(): boolean {
    const view = this.view();
    return view !== null && Date.parse(view.expiresAt) <= Date.now();
  }

  private close(view: ClosedView): void {
    this.stopExpiryTimer();
    this.closed.set(view);
    this.state.set('closed');
  }

  private serverMessage(error: HttpErrorResponse): string | null {
    const body = error.error as PspApiError | null;
    return body && typeof body === 'object' && typeof body.message === 'string' ? body.message : null;
  }
}
