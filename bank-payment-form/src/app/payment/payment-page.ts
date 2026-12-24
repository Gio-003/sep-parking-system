import { DecimalPipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, DestroyRef, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ActivatedRoute } from '@angular/router';
import { CardBrand, detectBrand } from './card-brand';
import {
  cvvValidator,
  expiryValidator,
  formatExpiry,
  formatPan,
  holderNameValidator,
  normalizePan,
  panValidator,
} from './card-validators';
import {
  BankApiError,
  CardPaymentResponse,
  PaymentApiService,
  PaymentForm,
  PaymentStatus,
} from './payment-api.service';
import { Redirector, safeRedirectUrl } from './redirector';

type State = 'loading' | 'ready' | 'submitting' | 'result' | 'unavailable';

/** Stranica bez forme: nepostojeće, isteklo ili iskorišćeno plaćanje, greška veze. */
interface UnavailableView {
  message: string;
  detail: string | null;
  returnUrl: string | null;
}

interface ResultView {
  status: PaymentStatus;
  message: string;
  redirectUrl: string | null;
}

type CardField = 'pan' | 'expiry' | 'securityCode' | 'cardHolderName';

const ERROR_MESSAGES: Record<CardField, Record<string, string>> = {
  pan: {
    required: 'Unesite broj kartice',
    pan: 'Broj kartice nije ispravan',
    unsupportedBrand: 'Kartica nije podržana',
  },
  expiry: {
    required: 'Unesite datum isteka',
    expiryFormat: 'Datum isteka mora biti u formatu MM/YY',
    expired: 'Kartica je istekla',
  },
  securityCode: {
    required: 'Unesite sigurnosni kod',
    cvv: 'Sigurnosni kod mora imati 3 cifre',
  },
  cardHolderName: {
    required: 'Unesite ime vlasnika kartice',
    holderName: 'Ime: 2–50 karaktera, samo slova, razmak, crtica i apostrof',
  },
};

export const MSG_EXPIRED = 'Rok za plaćanje je istekao';

/**
 * Forma za plaćanje karticom (/pay/:paymentId).
 * <p>
 * PCI DSS: PAN i CVV postoje samo u kontrolama forme i u telu POST zahteva. Ne upisuju se u
 * localStorage/sessionStorage, URL ni console, a brišu se iz forme čim stigne odgovor banke.
 */
@Component({
  selector: 'app-payment-page',
  imports: [ReactiveFormsModule, DecimalPipe],
  templateUrl: './payment-page.html',
  styleUrl: './payment-page.css',
})
export class PaymentPage {
  static readonly REDIRECT_SECONDS = 3;

  private readonly route = inject(ActivatedRoute);
  private readonly api = inject(PaymentApiService);
  private readonly redirector = inject(Redirector);
  private readonly fb = inject(NonNullableFormBuilder);

  protected readonly logos: readonly { brand: CardBrand; src: string; alt: string }[] = [
    { brand: 'VISA', src: 'assets/cards/visa.svg', alt: 'Visa' },
    { brand: 'MASTERCARD', src: 'assets/cards/mastercard.svg', alt: 'Mastercard' },
    { brand: 'DINACARD', src: 'assets/cards/dinacard.svg', alt: 'DinaCard' },
  ];

  protected readonly state = signal<State>('loading');
  protected readonly payment = signal<PaymentForm | null>(null);
  protected readonly unavailable = signal<UnavailableView | null>(null);
  protected readonly result = signal<ResultView | null>(null);
  /** Sekunde do expiresAt. */
  protected readonly remainingSeconds = signal(0);
  /** Sekunde do preusmerenja posle odgovora banke. */
  protected readonly redirectIn = signal(PaymentPage.REDIRECT_SECONDS);
  /** Opšta poruka banke za 400 (pokušaj nije potrošen). */
  protected readonly serverError = signal<string | null>(null);

  protected readonly form = this.fb.group({
    pan: ['', [Validators.required, panValidator]],
    expiry: ['', [Validators.required, expiryValidator()]],
    securityCode: ['', [Validators.required, cvvValidator]],
    cardHolderName: ['', [Validators.required, holderNameValidator]],
  });

  private readonly panValue = toSignal(this.form.controls.pan.valueChanges, { initialValue: '' });
  protected readonly brand = computed(() => detectBrand(this.panValue()));

  protected readonly remainingLabel = computed(() => {
    const total = this.remainingSeconds();
    const minutes = Math.floor(total / 60);
    const seconds = total % 60;
    return `${String(minutes).padStart(2, '0')}:${String(seconds).padStart(2, '0')}`;
  });

  private readonly paymentId: string;
  private expiryTimer: ReturnType<typeof setInterval> | null = null;
  private redirectTimer: ReturnType<typeof setInterval> | null = null;

  constructor() {
    inject(DestroyRef).onDestroy(() => {
      this.stopExpiryTimer();
      this.stopRedirectTimer();
    });
    this.paymentId = this.route.snapshot.paramMap.get('paymentId') ?? '';
    this.load();
  }

  // --- učitavanje i rok ---

  private load(): void {
    this.api.getForm(this.paymentId).subscribe({
      next: (form) => {
        this.payment.set(form);
        this.state.set('ready');
        this.startExpiryTimer(form.expiresAt);
      },
      error: (error: HttpErrorResponse) => this.showUnavailable(this.unavailableFrom(error)),
    });
  }

  private startExpiryTimer(expiresAt: string): void {
    const deadline = Date.parse(expiresAt);
    const tick = () => {
      const ms = deadline - Date.now();
      this.remainingSeconds.set(Math.max(0, Math.ceil(ms / 1000)));
      if (ms <= 0) {
        this.stopExpiryTimer();
        // dok zahtev čeka odgovor, ishod određuje banka
        if (this.state() === 'ready') {
          this.showUnavailable({ message: MSG_EXPIRED, detail: null, returnUrl: null });
        }
      }
    };
    tick();
    if (this.state() === 'ready') {
      this.expiryTimer = setInterval(tick, 1000);
    }
  }

  private stopExpiryTimer(): void {
    if (this.expiryTimer !== null) {
      clearInterval(this.expiryTimer);
      this.expiryTimer = null;
    }
  }

  // --- unos ---

  protected onPanInput(event: Event): void {
    this.reformat(event, this.form.controls.pan, formatPan);
  }

  protected onExpiryInput(event: Event): void {
    this.reformat(event, this.form.controls.expiry, formatExpiry);
  }

  private reformat(
    event: Event,
    control: { setValue(value: string): void },
    format: (raw: string) => string,
  ): void {
    const input = event.target as HTMLInputElement;
    const formatted = format(input.value);
    if (formatted !== input.value) {
      control.setValue(formatted);
    }
  }

  /** Poruka greške za polje, kad ga je korisnik napustio (ili pokušao slanje). */
  protected errorFor(field: CardField): string | null {
    const control = this.form.controls[field];
    if (!control.errors || !control.touched) {
      return null;
    }
    if (typeof control.errors['server'] === 'string') {
      return control.errors['server'];
    }
    const key = Object.keys(control.errors)[0];
    return ERROR_MESSAGES[field][key] ?? 'Neispravna vrednost';
  }

  // --- slanje ---

  protected submit(): void {
    // zaključavanje: posle prvog klika svaki sledeći se ignoriše
    if (this.state() !== 'ready') {
      return;
    }
    this.serverError.set(null);
    this.form.markAllAsTouched();
    if (this.form.invalid) {
      return;
    }
    this.state.set('submitting');
    const value = this.form.getRawValue();
    this.api
      .pay(this.paymentId, {
        pan: normalizePan(value.pan),
        securityCode: value.securityCode,
        cardHolderName: value.cardHolderName.trim(),
        expiry: value.expiry,
      })
      .subscribe({
        next: (response) => this.showResult(response),
        error: (error: HttpErrorResponse) => this.onPayError(error),
      });
  }

  private onPayError(error: HttpErrorResponse): void {
    const body = this.bankError(error);
    if (error.status === 400) {
      // format nije prošao proveru u banci; pokušaj NIJE potrošen
      for (const fieldError of body?.fieldErrors ?? []) {
        const control = this.form.get(fieldError.field);
        control?.setErrors({ ...control.errors, server: fieldError.message });
        control?.markAsTouched();
      }
      this.serverError.set(body?.message ?? 'Proverite unete podatke');
      if (this.remainingSeconds() > 0) {
        this.state.set('ready');
      } else {
        this.showUnavailable({ message: MSG_EXPIRED, detail: null, returnUrl: null });
      }
      return;
    }
    if (error.status === 404 || error.status === 410) {
      this.showUnavailable(this.unavailableFrom(error));
      return;
    }
    // pokušaj je možda potrošen: dugme ostaje zaključano, ishod zna prodavac
    this.showUnavailable({
      message: 'Ishod plaćanja nije potvrđen',
      detail:
        'Došlo je do greške u komunikaciji sa bankom. Ne pokušavajte ponovo, već proverite status plaćanja kod prodavca.',
      returnUrl: null,
    });
  }

  // --- rezultat i preusmerenje ---

  private showResult(response: CardPaymentResponse): void {
    this.clearCardData();
    this.stopExpiryTimer();
    const redirectUrl = safeRedirectUrl(response.redirectUrl);
    this.result.set({ status: response.status, message: response.message, redirectUrl });
    this.state.set('result');
    if (!redirectUrl) {
      return;
    }
    this.redirectIn.set(PaymentPage.REDIRECT_SECONDS);
    this.redirectTimer = setInterval(() => {
      const left = this.redirectIn() - 1;
      this.redirectIn.set(left);
      if (left <= 0) {
        this.leave(redirectUrl);
      }
    }, 1000);
  }

  protected continueNow(event: Event): void {
    event.preventDefault();
    const url = this.result()?.redirectUrl;
    if (url) {
      this.leave(url);
    }
  }

  private leave(url: string): void {
    this.stopRedirectTimer();
    this.redirector.go(url);
  }

  private stopRedirectTimer(): void {
    if (this.redirectTimer !== null) {
      clearInterval(this.redirectTimer);
      this.redirectTimer = null;
    }
  }

  // --- pomoćno ---

  private showUnavailable(view: UnavailableView): void {
    this.clearCardData();
    this.stopExpiryTimer();
    this.unavailable.set(view);
    this.state.set('unavailable');
  }

  /** 404/410 nose poruku banke; ostalo dobija opštu poruku. */
  private unavailableFrom(error: HttpErrorResponse): UnavailableView {
    const body = this.bankError(error);
    if ((error.status === 404 || error.status === 410) && body?.message) {
      return { message: body.message, detail: null, returnUrl: safeRedirectUrl(body.redirectUrl) };
    }
    if (error.status === 400 || error.status === 404) {
      return {
        message: 'Neispravan link za plaćanje',
        detail: 'Vratite se na prodavca i pokrenite plaćanje ponovo.',
        returnUrl: null,
      };
    }
    return {
      message: 'Banka trenutno nije dostupna',
      detail: 'Pokušajte ponovo za nekoliko minuta.',
      returnUrl: null,
    };
  }

  private bankError(error: HttpErrorResponse): BankApiError | null {
    return error.error && typeof error.error === 'object' ? (error.error as BankApiError) : null;
  }

  /** PAN i CVV ne ostaju u memoriji forme posle odgovora banke. */
  private clearCardData(): void {
    this.form.controls.pan.reset('');
    this.form.controls.securityCode.reset('');
  }
}
