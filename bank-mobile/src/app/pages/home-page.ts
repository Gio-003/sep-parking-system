import { DecimalPipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, inject, signal } from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { Account, BankApiService, errorMessage } from '../core/bank-api.service';
import { SessionService } from '../core/session';

/** Račun prijavljenog klijenta i ulaz u "Skeniraj i plati". */
@Component({
  selector: 'app-home-page',
  imports: [DecimalPipe, RouterLink],
  template: `
    @if (account(); as a) {
      <section class="card" data-testid="account">
        <p class="muted small">Tekući račun</p>
        <h1>{{ a.fullName }}</h1>
        <p class="acc">{{ a.accountNumber }}</p>
        <dl class="summary">
          <div>
            <dt>Raspoloživo</dt>
            <dd data-testid="available">{{ a.available | number: '1.2-2' }} {{ a.currency }}</dd>
          </div>
          <div>
            <dt>Rezervisano</dt>
            <dd>{{ a.reserved | number: '1.2-2' }} {{ a.currency }}</dd>
          </div>
        </dl>
      </section>
      <a class="button scan" routerLink="/plati" data-testid="scan">Skeniraj i plati</a>
    } @else if (error()) {
      <section class="card notice" role="alert">{{ error() }}</section>
    } @else {
      <section class="card notice" aria-busy="true">Učitavanje…</section>
    }
  `,
  styles: `
    .acc { margin: 0 0 16px; font-family: ui-monospace, Menlo, monospace; }
    .scan { font-size: 1.1rem; padding: 18px; }
  `,
})
export class HomePage {
  private readonly api = inject(BankApiService);
  private readonly session = inject(SessionService);
  private readonly router = inject(Router);

  protected readonly account = signal<Account | null>(null);
  protected readonly error = signal<string | null>(null);

  constructor() {
    this.api.account().subscribe({
      next: (a) => this.account.set(a),
      error: (e: HttpErrorResponse) => {
        if (e.status === 401) {
          this.session.clear();
          this.router.navigate(['/prijava']);
        } else {
          this.error.set(errorMessage(e));
        }
      },
    });
  }
}
