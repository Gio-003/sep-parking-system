import { Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { AuthService } from '../core/auth.service';
import { errorMessage } from '../core/format';

/** Ista pravila kao na serveru: 8–72 znaka, bar jedno slovo i jedna cifra. */
export const PASSWORD_PATTERN = /^(?=.*\p{L})(?=.*\d).{8,72}$/u;

@Component({
  selector: 'app-register-page',
  imports: [ReactiveFormsModule, RouterLink],
  templateUrl: './register-page.html',
})
export class RegisterPage {
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);

  protected readonly form = inject(FormBuilder).nonNullable.group({
    fullName: ['', [Validators.required, Validators.minLength(2), Validators.maxLength(100)]],
    email: ['', [Validators.required, Validators.email, Validators.maxLength(254)]],
    password: ['', [Validators.required, Validators.pattern(PASSWORD_PATTERN)]],
  });
  protected readonly submitting = signal(false);
  protected readonly error = signal<string | null>(null);

  protected invalid(name: 'fullName' | 'email' | 'password'): boolean {
    const c = this.form.controls[name];
    return c.touched && c.invalid;
  }

  protected submit(): void {
    if (this.form.invalid || this.submitting()) {
      this.form.markAllAsTouched();
      return;
    }
    const { email, fullName, password } = this.form.getRawValue();
    this.submitting.set(true);
    this.error.set(null);
    this.auth.register(email, fullName, password).subscribe({
      next: () => this.router.navigate(['/vozila'], { queryParams: { dobrodosli: 1 } }),
      error: (e: unknown) => {
        this.submitting.set(false);
        this.error.set(errorMessage(e));
      },
    });
  }
}
