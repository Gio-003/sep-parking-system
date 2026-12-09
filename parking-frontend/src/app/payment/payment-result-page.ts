import { DatePipe, DecimalPipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, DestroyRef, inject, input, OnInit, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { Order } from '../core/api.models';
import { errorMessage, formatDuration } from '../core/format';
import { ParkingApiService } from '../core/parking-api.service';

/** koliko često se čita status dok ishod nije poznat */
export const POLL_MS = 2000;
/** posle ovoliko čekanja stranica prestaje da proverava i upućuje na istoriju */
export const GIVE_UP_MS = 3 * 60 * 1000;

type View = 'loading' | 'processing' | 'paid' | 'refund' | 'failed' | 'expired' | 'unknown' | 'notFound' | 'error';

/**
 * Stranica na koju PSP vraća kupca (successUrl, failedUrl, errorUrl). Služi samo za prikaz:
 * status se uvek čita iz parking-backend-a, a ne iz adrese, jer kupac adresu može da izmeni.
 * Dok webhook ne stigne prikazuje "Plaćanje se obrađuje" i ponovo pita backend; backend posle
 * 1 min sam proverava status kod PSP-a.
 */
@Component({
  selector: 'app-payment-result-page',
  imports: [DatePipe, DecimalPipe, RouterLink],
  templateUrl: './payment-result-page.html',
  styleUrl: './payment-result-page.css',
})
export class PaymentResultPage implements OnInit {
  private readonly api = inject(ParkingApiService);

  /** ?merchantOrderId=... koji PSP dodaje na adresu povratka */
  readonly merchantOrderId = input<string | undefined>();

  protected readonly view = signal<View>('loading');
  protected readonly order = signal<Order | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly duration = formatDuration;
  protected readonly retryLink = computed(() => {
    const o = this.order();
    return o ? { zona: o.zoneId } : {};
  });

  private timer: ReturnType<typeof setTimeout> | null = null;
  private startedAt = Date.now();

  constructor() {
    inject(DestroyRef).onDestroy(() => this.stop());
  }

  ngOnInit(): void {
    const id = this.merchantOrderId();
    if (!id) {
      this.view.set('notFound');
      return;
    }
    this.startedAt = Date.now();
    this.poll(id);
  }

  private poll(id: string): void {
    this.api.order(id).subscribe({
      next: (order) => this.show(id, order),
      error: (e: HttpErrorResponse) => {
        if (e.status === 404) {
          this.view.set('notFound');
          return;
        }
        // privremena greška: nastavlja se provera
        this.error.set(errorMessage(e));
        this.scheduleNext(id);
      },
    });
  }

  private show(id: string, order: Order): void {
    this.order.set(order);
    this.error.set(null);
    switch (order.status) {
      case 'PAID':
        this.view.set('paid');
        return;
      case 'REFUND_PENDING':
      case 'REFUNDED':
        this.view.set('refund');
        return;
      case 'FAILED':
        this.view.set('failed');
        return;
      case 'EXPIRED':
        this.view.set('expired');
        return;
      default:
        this.view.set('processing');
        this.scheduleNext(id);
    }
  }

  private scheduleNext(id: string): void {
    if (Date.now() - this.startedAt >= GIVE_UP_MS) {
      this.view.set('unknown');
      return;
    }
    this.timer = setTimeout(() => this.poll(id), POLL_MS);
  }

  private stop(): void {
    if (this.timer !== null) {
      clearTimeout(this.timer);
      this.timer = null;
    }
  }
}
