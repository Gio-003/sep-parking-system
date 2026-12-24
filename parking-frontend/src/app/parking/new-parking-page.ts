import { DatePipe, DecimalPipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, DestroyRef, inject, input, OnInit, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { forkJoin } from 'rxjs';
import { QuoteOption, Vehicle, Zone, ZoneQuote } from '../core/api.models';
import { errorMessage, formatDuration } from '../core/format';
import { ParkingApiService } from '../core/parking-api.service';
import { Redirector, safeRedirectUrl } from '../core/redirector';

/** ponuda trajanja se osvežava ovoliko često (cena zavisi od trenutnog vremena) */
export const QUOTE_REFRESH_MS = 60_000;

/**
 * loading: zone i vozila; ready: izbor; paying: POST porudžbine u toku (sve zaključano);
 * leaving: preusmerenje na PSP; failed: zone ili vozila nisu učitani.
 */
type State = 'loading' | 'ready' | 'paying' | 'leaving' | 'failed';

/**
 * Pokretanje parkiranja: zona, vozilo i trajanje, pa plaćanje.
 * <p>
 * Ponuda trajanja i cene dolazi sa servera ({@code /api/zones/{id}/quote}) i prikazuje se samo kao
 * tekst. Pri plaćanju se šalje izabrana cena kao {@code expectedAmount}: server iznos računa sam,
 * a ako se cena u međuvremenu promenila (409), ponuda se osvežava i korisnik potvrđuje ponovo.
 * Posle uspešnog POST-a dugme ostaje zaključano i kupac ide na PSP; dupli klik ne pravi drugu
 * porudžbinu ni na serveru (ista porudžbina se vraća).
 */
@Component({
  selector: 'app-new-parking-page',
  imports: [DecimalPipe, DatePipe, RouterLink],
  templateUrl: './new-parking-page.html',
  styleUrl: './new-parking-page.css',
})
export class NewParkingPage implements OnInit {
  private readonly api = inject(ParkingApiService);
  private readonly redirector = inject(Redirector);

  /** ?zona=<id> sa stranice zona */
  readonly zona = input<string | undefined>();

  protected readonly state = signal<State>('loading');
  protected readonly zones = signal<Zone[]>([]);
  protected readonly vehicles = signal<Vehicle[]>([]);
  protected readonly zoneId = signal<number | null>(null);
  protected readonly vehicleId = signal<number | null>(null);
  protected readonly quote = signal<ZoneQuote | null>(null);
  protected readonly quoteLoading = signal(false);
  protected readonly selected = signal<QuoteOption | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly notice = signal<string | null>(null);
  protected readonly continueUrl = signal<string | null>(null);

  protected readonly zone = computed(() => this.zones().find((z) => z.id === this.zoneId()) ?? null);
  protected readonly vehicle = computed(() => this.vehicles().find((v) => v.id === this.vehicleId()) ?? null);
  protected readonly canPay = computed(
    () => this.state() === 'ready' && this.vehicle() !== null && this.selected() !== null && !this.quoteLoading(),
  );
  protected readonly duration = formatDuration;

  private refreshTimer: ReturnType<typeof setInterval> | null = null;

  constructor() {
    inject(DestroyRef).onDestroy(() => this.stopRefresh());
  }

  ngOnInit(): void {
    forkJoin({ zones: this.api.zones(), vehicles: this.api.vehicles() }).subscribe({
      next: ({ zones, vehicles }) => {
        this.zones.set(zones);
        this.vehicles.set(vehicles);
        if (vehicles.length === 1) {
          this.vehicleId.set(vehicles[0].id);
        }
        this.state.set('ready');
        const requested = Number(this.zona());
        const initial = zones.find((z) => z.id === requested) ?? null;
        if (initial) {
          this.selectZone(initial.id);
        }
      },
      error: (e: unknown) => {
        this.error.set(errorMessage(e));
        this.state.set('failed');
      },
    });
  }

  protected onZoneChange(event: Event): void {
    const value = Number((event.target as HTMLSelectElement).value);
    this.selectZone(Number.isFinite(value) && value > 0 ? value : null);
  }

  protected onVehicleChange(event: Event): void {
    const value = Number((event.target as HTMLSelectElement).value);
    this.vehicleId.set(Number.isFinite(value) && value > 0 ? value : null);
  }

  protected choose(option: QuoteOption): void {
    if (this.state() === 'ready') {
      this.selected.set(option);
      this.error.set(null);
    }
  }

  private selectZone(id: number | null): void {
    this.zoneId.set(id);
    this.selected.set(null);
    this.quote.set(null);
    this.error.set(null);
    this.notice.set(null);
    this.stopRefresh();
    if (id !== null) {
      this.loadQuote();
      this.refreshTimer = setInterval(() => this.loadQuote(), QUOTE_REFRESH_MS);
    }
  }

  /** Učitava ponudu; izabrano trajanje ostaje izabrano ako ga i dalje ima (sa novom cenom). */
  private loadQuote(): void {
    const id = this.zoneId();
    if (id === null || this.state() !== 'ready') {
      return;
    }
    this.quoteLoading.set(true);
    this.api.quote(id).subscribe({
      next: (q) => {
        if (this.zoneId() !== id) {
          return;
        }
        this.quote.set(q);
        const previous = this.selected();
        const same = previous ? q.options.find((o) => o.durationMinutes === previous.durationMinutes) : undefined;
        if (previous && !same) {
          this.notice.set('Izabrano trajanje više nije dostupno. Izaberite drugo.');
        } else if (previous && same && same.amount !== previous.amount) {
          this.notice.set(`Cena se promenila: ${same.amount.toFixed(2)} ${q.currency}. Proverite pre plaćanja.`);
        }
        this.selected.set(same ?? null);
        this.quoteLoading.set(false);
      },
      error: (e: unknown) => {
        this.error.set(errorMessage(e));
        this.quoteLoading.set(false);
      },
    });
  }

  protected pay(): void {
    const zone = this.zone();
    const vehicle = this.vehicle();
    const option = this.selected();
    // zaključavanje: dok POST traje (i posle uspeha) ostali klikovi se ignorišu
    if (!this.canPay() || !zone || !vehicle || !option) {
      return;
    }
    this.state.set('paying');
    this.error.set(null);
    this.notice.set(null);
    this.api
      .createOrder({
        zoneId: zone.id,
        vehicleId: vehicle.id,
        durationMinutes: option.durationMinutes,
        expectedAmount: option.amount,
      })
      .subscribe({
        next: (order) => {
          const url = safeRedirectUrl(order.paymentPageUrl);
          if (!url) {
            this.error.set('Plaćanje trenutno nije moguće. Pokušajte ponovo.');
            this.state.set('ready');
            return;
          }
          this.stopRefresh();
          this.continueUrl.set(url);
          this.state.set('leaving');
          this.redirector.go(url);
        },
        error: (e: HttpErrorResponse) => this.onPayError(e),
      });
  }

  private onPayError(e: HttpErrorResponse): void {
    this.state.set('ready');
    this.error.set(errorMessage(e));
    if (e.status === 409 || e.status === 422) {
      // cena ili pravila su se promenili: nova ponuda, korisnik potvrđuje ponovo
      this.selected.set(null);
      this.loadQuote();
    }
  }

  protected continueNow(event: Event): void {
    event.preventDefault();
    const url = this.continueUrl();
    if (url) {
      this.redirector.go(url);
    }
  }

  private stopRefresh(): void {
    if (this.refreshTimer !== null) {
      clearInterval(this.refreshTimer);
      this.refreshTimer = null;
    }
  }
}
