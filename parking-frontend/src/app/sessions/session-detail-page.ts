import { DatePipe, DecimalPipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, inject, input, OnInit, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { PaymentCheck, SessionChange, SessionDetail } from '../core/api.models';
import { errorMessage, formatDuration } from '../core/format';
import { ParkingApiService } from '../core/parking-api.service';
import { ORDER_STATUS_LABELS } from '../history/history-page';

/**
 * Jedno parkiranje: vozilo, zona, početak i kraj, uplate sa identifikatorima transakcije i trag
 * promena. "Proveri plaćanje" pita PSP po GLOBAL_TRANSACTION_ID-u (preko parking-backend-a) i
 * prikazuje da li PSP potvrđuje uplatu.
 */
@Component({
  selector: 'app-session-detail-page',
  imports: [DatePipe, DecimalPipe, RouterLink],
  templateUrl: './session-detail-page.html',
  styleUrl: './session-detail-page.css',
})
export class SessionDetailPage implements OnInit {
  private readonly api = inject(ParkingApiService);

  /** :id iz rute */
  readonly id = input.required<string>();

  protected readonly detail = signal<SessionDetail | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly notFound = signal(false);
  protected readonly checking = signal(false);
  protected readonly check = signal<PaymentCheck | null>(null);
  protected readonly checkError = signal<string | null>(null);
  protected readonly duration = formatDuration;
  protected readonly statusLabel = ORDER_STATUS_LABELS;

  ngOnInit(): void {
    this.api.session(Number(this.id())).subscribe({
      next: (d) => this.detail.set(d),
      error: (e: HttpErrorResponse) => {
        if (e.status === 404 || e.status === 400) {
          this.notFound.set(true);
        } else {
          this.error.set(errorMessage(e));
        }
      },
    });
  }

  protected changeLabel(status: SessionChange['toStatus']): string {
    if (status === 'GRACE') {
      return 'Produženje u obradi';
    }
    return status === 'ACTIVE' ? 'Aktivirano' : 'Isteklo';
  }

  protected checkPayment(): void {
    if (this.checking()) {
      return;
    }
    this.checking.set(true);
    this.checkError.set(null);
    this.api.paymentCheck(Number(this.id())).subscribe({
      next: (c) => {
        this.check.set(c);
        this.checking.set(false);
      },
      error: (e: unknown) => {
        this.checkError.set(errorMessage(e));
        this.checking.set(false);
      },
    });
  }
}
