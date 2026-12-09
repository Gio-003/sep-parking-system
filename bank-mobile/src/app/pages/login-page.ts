import { Component, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Router } from '@angular/router';
import { BankApiService, errorMessage } from '../core/bank-api.service';
import { SessionService } from '../core/session';

@Component({
  selector: 'app-login-page',
  imports: [FormsModule],
  template: `
    <section class="card">
      <h1>Prijava</h1>
      <p class="muted small">Prijavite se kao klijent banke. Plaćanje ide sa vašeg računa.</p>
      <form (ngSubmit)="submit()" novalidate>
        <label for="username">Korisničko ime</label>
        <input id="username" name="username" [(ngModel)]="username" autocomplete="username"
          autocapitalize="none" required />
        <label for="password">Lozinka</label>
        <input id="password" name="password" type="password" [(ngModel)]="password"
          autocomplete="current-password" required />
        @if (error()) {
          <p class="form-error" role="alert" data-testid="error">{{ error() }}</p>
        }
        <button class="button" type="submit" [disabled]="busy() || !username || !password" data-testid="submit">
          {{ busy() ? 'Prijava…' : 'Prijavi se' }}
        </button>
      </form>
    </section>
  `,
})
export class LoginPage {
  private readonly api = inject(BankApiService);
  private readonly session = inject(SessionService);
  private readonly router = inject(Router);

  protected username = '';
  protected password = '';
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);

  protected submit(): void {
    if (this.busy() || !this.username || !this.password) {
      return;
    }
    this.busy.set(true);
    this.error.set(null);
    this.api.login(this.username.trim(), this.password).subscribe({
      next: (r) => {
        this.session.set({ token: r.token, expiresAt: r.expiresAt, fullName: r.fullName });
        this.password = '';
        this.router.navigate(['/']);
      },
      error: (e: unknown) => {
        this.busy.set(false);
        this.error.set(errorMessage(e));
      },
    });
  }
}
