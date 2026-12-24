import { DecimalPipe } from '@angular/common';
import { Component, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { Zone } from '../core/api.models';
import { AuthService } from '../core/auth.service';
import { errorMessage, formatDuration, shortTime } from '../core/format';
import { ParkingApiService } from '../core/parking-api.service';

/** Pregled zona sa cenovnikom i pravilima (javno, i bez prijave). */
@Component({
  selector: 'app-zones-page',
  imports: [DecimalPipe, RouterLink],
  templateUrl: './zones-page.html',
  styleUrl: './zones-page.css',
})
export class ZonesPage {
  private readonly api = inject(ParkingApiService);
  protected readonly auth = inject(AuthService);

  protected readonly zones = signal<Zone[] | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly duration = formatDuration;

  constructor() {
    this.api.zones().subscribe({
      next: (zones) => this.zones.set(zones),
      error: (e: unknown) => this.error.set(errorMessage(e)),
    });
  }

  protected interval(from: string, to: string): string {
    if (from === to) {
      return 'ceo dan';
    }
    return `${shortTime(from)}–${to.startsWith('00:00') ? '24:00' : shortTime(to)}`;
  }
}
