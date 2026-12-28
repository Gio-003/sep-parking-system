import { DatePipe, DecimalPipe } from '@angular/common';
import { Component, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { forkJoin } from 'rxjs';
import { Order, OrderStatus, Session } from '../core/api.models';
import { errorMessage, formatDuration } from '../core/format';
import { ParkingApiService } from '../core/parking-api.service';

export const ORDER_STATUS_LABELS: Record<OrderStatus, string> = {
  CREATED: 'Kreirano',
  PENDING: 'Čeka plaćanje',
  PAID: 'Plaćeno',
  FAILED: 'Neuspešno',
  EXPIRED: 'Isteklo',
  REFUND_PENDING: 'Novac se vraća',
  REFUNDED: 'Novac vraćen',
};

const ORDER_STATUS_CLASS: Record<OrderStatus, string> = {
  CREATED: 'neutral',
  PENDING: 'warning',
  PAID: 'success',
  FAILED: 'danger',
  EXPIRED: 'neutral',
  REFUND_PENDING: 'warning',
  REFUNDED: 'neutral',
};

/** Istorija parkiranja (sesije) i izvršenih plaćanja (porudžbine). */
@Component({
  selector: 'app-history-page',
  imports: [DatePipe, DecimalPipe, RouterLink],
  templateUrl: './history-page.html',
  styleUrl: './history-page.css',
})
export class HistoryPage {
  private readonly api = inject(ParkingApiService);

  protected readonly tab = signal<'sessions' | 'payments'>('sessions');
  protected readonly sessions = signal<Session[] | null>(null);
  protected readonly orders = signal<Order[] | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly duration = formatDuration;
  protected readonly statusLabel = ORDER_STATUS_LABELS;
  protected readonly statusClass = ORDER_STATUS_CLASS;

  constructor() {
    forkJoin({ sessions: this.api.sessions(), orders: this.api.orders() }).subscribe({
      next: ({ sessions, orders }) => {
        this.sessions.set(sessions);
        this.orders.set(orders);
      },
      error: (e: unknown) => this.error.set(errorMessage(e)),
    });
  }
}
