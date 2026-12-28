import { DatePipe, DecimalPipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, inject, input, OnInit, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { ApiError, ExtensionQuote } from '../core/api.models';
import { errorMessage, formatDuration } from '../core/format';
import { ParkingApiService } from '../core/parking-api.service';
import { Redirector, safeRedirectUrl } from '../core/redirector';

type State = 'loading' | 'ready' | 'paying' | 'leaving' | 'failed';

/**
 * Ekran produženja: trajanja i cene iz {@code extension-quote}, POST sa {@code expectedAmount},
 * preusmerenje na {@code paymentPageUrl}. 409 "Cena se promenila" osvežava ponudu; 409
 * "produženje u toku" nudi nastavak postojećeg plaćanja.
 */
@Component({
  selector: 'app-extend-session-page',
  imports: [DatePipe, DecimalPipe, RouterLink],
  templateUrl: './extend-session-page.html',
  styleUrl: './extend-session-page.css',
})
export class ExtendSessionPage implements OnInit {
  private readonly api = inject(ParkingApiService);
  private readonly redirector = inject(Redirector);

  readonly id = input.required<string>();

  protected readonly state = signal<State>('loading');
  protected readonly quote = signal<ExtensionQuote | null>(null);
  protected readonly selectedMinutes = signal<number | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly notice = signal<string | null>(null);
  protected readonly continueUrl = signal<string | null>(null);
  protected readonly duration = formatDuration;

  protected readonly selected = computed(() => {
    const minutes = this.selectedMinutes();
    const q = this.quote();
    return minutes === null || !q ? null : (q.options.find((o) => o.durationMinutes === minutes) ?? null);
  });
  protected readonly canPay = computed(
    () => this.state() === 'ready' && this.selected() !== null && !this.quote()?.unavailableReason,
  );

  ngOnInit(): void {
    this.loadQuote();
  }

  protected choose(minutes: number): void {
    if (this.state() === 'ready') {
      this.selectedMinutes.set(minutes);
      this.error.set(null);
    }
  }

  protected pay(): void {
    const option = this.selected();
    if (!this.canPay() || !option) {
      return;
    }
    this.state.set('paying');
    this.error.set(null);
    this.notice.set(null);
    this.continueUrl.set(null);
    this.api.startExtension(Number(this.id()), option.durationMinutes, option.amount).subscribe({
      next: (ext) => this.leave(ext.paymentPageUrl),
      error: (e: HttpErrorResponse) => this.onPayError(e),
    });
  }

  protected continueNow(event: Event): void {
    event.preventDefault();
    const url = this.continueUrl();
    if (url) {
      this.redirector.go(url);
    }
  }

  private loadQuote(keepSelection = false): void {
    this.api.extensionQuote(Number(this.id())).subscribe({
      next: (q) => {
        this.quote.set(q);
        if (!keepSelection) {
          this.selectedMinutes.set(null);
        } else {
          const minutes = this.selectedMinutes();
          if (minutes !== null && !q.options.some((o) => o.durationMinutes === minutes)) {
            this.selectedMinutes.set(null);
          }
        }
        this.state.set('ready');
      },
      error: (e: unknown) => {
        this.error.set(errorMessage(e));
        this.state.set('failed');
      },
    });
  }

  private onPayError(e: HttpErrorResponse): void {
    this.state.set('ready');
    const body = e.error as ApiError | null;
    if (e.status === 409 && (body?.paymentPageUrl || body?.message === 'Produženje je već u toku')) {
      this.error.set(null);
      this.notice.set('Produženje je već u toku.');
      this.continueUrl.set(safeRedirectUrl(body?.paymentPageUrl ?? null));
      return;
    }
    this.error.set(errorMessage(e));
    if (e.status === 409 && body?.message === 'Cena se promenila') {
      this.notice.set('Cena se promenila. Proverite novu cenu pre plaćanja.');
      this.loadQuote(true);
    }
  }

  private leave(paymentPageUrl: string | null): void {
    const url = safeRedirectUrl(paymentPageUrl);
    if (!url) {
      this.error.set('Plaćanje trenutno nije moguće. Pokušajte ponovo.');
      this.state.set('ready');
      return;
    }
    this.continueUrl.set(url);
    this.state.set('leaving');
    this.redirector.go(url);
  }
}
