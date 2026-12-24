import { Component, inject, input, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { Vehicle } from '../core/api.models';
import { errorMessage } from '../core/format';
import { ParkingApiService } from '../core/parking-api.service';

/** Ista pravila kao na serveru: posle uklanjanja razmaka, crtica i tačaka 2–10 slova ili cifara. */
export const REGISTRATION_PATTERN = /^[A-Za-zČĆŽŠĐčćžšđ0-9\s.\-]{2,20}$/;

@Component({
  selector: 'app-vehicles-page',
  imports: [ReactiveFormsModule, RouterLink],
  templateUrl: './vehicles-page.html',
  styleUrl: './vehicles-page.css',
})
export class VehiclesPage {
  private readonly api = inject(ParkingApiService);

  /** ?dobrodosli=1 posle registracije */
  readonly dobrodosli = input<string | undefined>();

  protected readonly vehicles = signal<Vehicle[] | null>(null);
  protected readonly loadError = signal<string | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly saving = signal(false);
  protected readonly removing = signal<number | null>(null);

  protected readonly form = inject(FormBuilder).nonNullable.group({
    registration: ['', [Validators.required, Validators.pattern(REGISTRATION_PATTERN)]],
    label: ['', Validators.maxLength(40)],
  });

  constructor() {
    this.load();
  }

  private load(): void {
    this.api.vehicles().subscribe({
      next: (v) => this.vehicles.set(v),
      error: (e: unknown) => this.loadError.set(errorMessage(e)),
    });
  }

  protected add(): void {
    if (this.form.invalid || this.saving()) {
      this.form.markAllAsTouched();
      return;
    }
    const { registration, label } = this.form.getRawValue();
    this.saving.set(true);
    this.error.set(null);
    this.api.addVehicle(registration, label.trim() || null).subscribe({
      next: (v) => {
        this.vehicles.update((list) => [...(list ?? []), v]);
        this.form.reset();
        this.saving.set(false);
      },
      error: (e: unknown) => {
        this.error.set(errorMessage(e));
        this.saving.set(false);
      },
    });
  }

  protected remove(v: Vehicle): void {
    if (this.removing() !== null) {
      return;
    }
    this.removing.set(v.id);
    this.error.set(null);
    this.api.removeVehicle(v.id).subscribe({
      next: () => {
        this.vehicles.update((list) => (list ?? []).filter((x) => x.id !== v.id));
        this.removing.set(null);
      },
      error: (e: unknown) => {
        this.error.set(errorMessage(e));
        this.removing.set(null);
      },
    });
  }
}
