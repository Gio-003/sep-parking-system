import { Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { User } from '../core/api.models';
import { AuthService } from '../core/auth.service';
import { errorMessage } from '../core/format';
import { ParkingApiService } from '../core/parking-api.service';

@Component({
  selector: 'app-profile-page',
  imports: [ReactiveFormsModule],
  templateUrl: './profile-page.html',
})
export class ProfilePage {
  private readonly api = inject(ParkingApiService);
  private readonly auth = inject(AuthService);

  protected readonly profile = signal<User | null>(null);
  protected readonly loadError = signal<string | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly saved = signal(false);
  protected readonly saving = signal(false);

  protected readonly form = inject(FormBuilder).nonNullable.group({
    notifyBeforeMinutes: [5, [Validators.required, Validators.min(1), Validators.max(60)]],
  });

  constructor() {
    this.api.profile().subscribe({
      next: (user) => {
        this.profile.set(user);
        this.form.controls.notifyBeforeMinutes.setValue(user.notifyBeforeMinutes);
      },
      error: (e: unknown) => this.loadError.set(errorMessage(e)),
    });
  }

  protected save(): void {
    if (this.form.invalid || this.saving()) {
      this.form.markAllAsTouched();
      return;
    }
    this.saving.set(true);
    this.error.set(null);
    this.saved.set(false);
    this.api.updateProfile(Number(this.form.controls.notifyBeforeMinutes.getRawValue())).subscribe({
      next: (user) => {
        this.profile.set(user);
        this.auth.replaceUser(user);
        this.saving.set(false);
        this.saved.set(true);
      },
      error: (e: unknown) => {
        this.error.set(errorMessage(e));
        this.saving.set(false);
      },
    });
  }
}
