
import { Component, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';

import {
  ClientPaymentMethodService,
  ClientSummary,
  PaymentMethodView,
  UpdateClientRequest
} from '../../service/client-payment-method.service';

@Component({
  selector: 'app-client-view',
  standalone: true,
  imports: [CommonModule, FormsModule],
  templateUrl: './client-view.html',
  styleUrl: './client-view.css',
})
export class ClientView implements OnInit {

  client: ClientSummary | null = null;
  paymentMethods: PaymentMethodView[] = [];

  editMode = false;

  loading = false;
  loadingPayments = false;
  saving = false;

  errorMessage = '';
  successMessage = '';

  editForm: UpdateClientRequest = {
    name: '',
    contactEmail: '',
    successUrl: '',
    failedUrl: '',
    errorUrl: ''
  };

  constructor(
    private clientPaymentMethodService: ClientPaymentMethodService
  ) {}

  ngOnInit(): void {
    this.loadClientInfo();
    this.loadPaymentMethods();
  }

  // Preuzimanje podataka o klijentu
  loadClientInfo(): void {
    this.loading = true;

    this.clientPaymentMethodService.getMyInfo().subscribe({
      next: (client) => {
        this.client = client;
        this.resetForm();
        this.loading = false;
      },
      error: (error) => {
        console.error('Error loading client information:', error);
        this.errorMessage = 'Failed to load client information.';
        this.loading = false;
      }
    });
  }

  // Preuzimanje svih payment metoda
  loadPaymentMethods(): void {
    this.loadingPayments = true;

    this.clientPaymentMethodService.list().subscribe({
      next: (methods) => {
        this.paymentMethods = methods;
        this.loadingPayments = false;
      },
      error: (error) => {
        console.error('Error loading payment methods:', error);
        this.errorMessage = 'Failed to load payment methods.';
        this.loadingPayments = false;
      }
    });
  }

  // Kopiranje trenutnih podataka u formu
  resetForm(): void {
    if (!this.client) return;

    this.editForm = {
      name: this.client.name,
      contactEmail: this.client.contactEmail,
      successUrl: this.client.successUrl,
      failedUrl: this.client.failedUrl,
      errorUrl: this.client.errorUrl
    };
  }

  // Ulazak u režim izmene
  enableEdit(): void {
    this.resetForm();
    this.editMode = true;
    this.errorMessage = '';
    this.successMessage = '';
  }

  // Otkazivanje izmene
  cancelEdit(): void {
    this.resetForm();
    this.editMode = false;
    this.errorMessage = '';
  }

  // Čuvanje izmenjenih podataka
  saveChanges(): void {
    if (!this.client) return;

    this.saving = true;
    this.errorMessage = '';
    this.successMessage = '';

    this.clientPaymentMethodService.update(
      this.client.merchantId,
      this.editForm
    ).subscribe({
      next: (updatedClient) => {
        this.client = updatedClient;
        this.resetForm();

        this.editMode = false;
        this.saving = false;

        this.successMessage = 'Client information updated successfully.';
      },
      error: (error) => {
        console.error('Error updating client:', error);

        this.errorMessage =
          error.error?.message || 'Failed to update client information.';

        this.saving = false;
      }
    });
  }

  // Dodavanje payment metode
  subscribeToPaymentMethod(method: PaymentMethodView): void {
    this.errorMessage = '';
    this.successMessage = '';

    this.clientPaymentMethodService.subscribe(method.code).subscribe({
      next: () => {
        this.successMessage =
          `${method.name} has been successfully added.`;

        this.loadPaymentMethods();
      },
      error: (error) => {
        console.error('Error subscribing to payment method:', error);

        this.errorMessage =
          error.error?.message || 'Failed to subscribe to payment method.';
      }
    });
  }

  // Aktiviranje ili deaktiviranje payment metode
  togglePaymentMethod(method: PaymentMethodView): void {
    this.errorMessage = '';
    this.successMessage = '';

    const newStatus = !method.active;

    this.clientPaymentMethodService.setActive(
      method.code,
      newStatus
    ).subscribe({
      next: () => {
        this.successMessage = newStatus
          ? `${method.name} has been activated.`
          : `${method.name} has been deactivated.`;

        this.loadPaymentMethods();
      },
      error: (error) => {
        console.error('Error changing payment method status:', error);

        this.errorMessage =
          error.error?.message || 'Failed to change payment method status.';
      }
    });
  }

}
