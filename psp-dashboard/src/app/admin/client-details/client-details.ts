
import { Component, EventEmitter, Input, OnInit, Output } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';

import {
  AdminService,
  ClientSummary,
  UpdateClientRequest,
  PaymentMethodView
} from '../../service/admin.service';

@Component({
  selector: 'app-client-details',
  standalone: true,
  imports: [CommonModule, FormsModule],
  templateUrl: './client-details.html',
  styleUrl: './client-details.css'
})
export class ClientDetails implements OnInit {

  @Input({ required: true }) merchantId!: string;
  @Output() back = new EventEmitter<void>();

  client: ClientSummary | null = null;

  paymentMethods: PaymentMethodView[] = [];

  loading = false;
  saving = false;
  paymentMethodsLoading = false;

  errorMessage = '';
  successMessage = '';
  paymentMethodsError = '';

  constructor(private adminService: AdminService) {}

  ngOnInit(): void {
    this.loadClient();
  }

  loadClient(): void {
    this.loading = true;
    this.errorMessage = '';

    this.adminService.getClientByMerchantId(this.merchantId).subscribe({
      next: (client) => {
        this.client = { ...client };
        this.loading = false;

        this.loadPaymentMethods(client.id);
      },
      error: (error) => {
        console.error(error);
        this.errorMessage = 'Failed to load client details.';
        this.loading = false;
      }
    });
  }

  loadPaymentMethods(clientId: number): void {
    this.paymentMethodsLoading = true;
    this.paymentMethodsError = '';

    this.adminService.getClientPaymentMethods(clientId).subscribe({
      next: (methods) => {
        this.paymentMethods = methods;
        this.paymentMethodsLoading = false;
      },
      error: (error) => {
        console.error(error);
        this.paymentMethodsError = 'Failed to load payment methods.';
        this.paymentMethodsLoading = false;
      }
    });
  }

  saveChanges(): void {
    if (!this.client || this.saving) {
      return;
    }

    this.saving = true;
    this.errorMessage = '';
    this.successMessage = '';

    const request: UpdateClientRequest = {
      name: this.client.name,
      contactEmail: this.client.contactEmail,
      successUrl: this.client.successUrl,
      failedUrl: this.client.failedUrl,
      errorUrl: this.client.errorUrl
    };

    this.adminService.updateClient(
      this.client.merchantId,
      request
    ).subscribe({
      next: (updatedClient) => {
        this.client = { ...updatedClient };
        this.saving = false;
        this.successMessage = 'Client information successfully updated.';
      },
      error: (error) => {
        console.error(error);
        this.saving = false;
        this.errorMessage = error.error?.message ||
          'Failed to update client information.';
      }
    });
  }

  changeStatus(): void {
    if (!this.client || this.saving) {
      return;
    }

    const newStatus = !this.client.active;

    this.saving = true;
    this.errorMessage = '';
    this.successMessage = '';

    this.adminService.updateClientStatus(
      this.client.id,
      newStatus
    ).subscribe({
      next: (updatedClient) => {
        this.client = { ...updatedClient };
        this.saving = false;
        this.successMessage = `Client successfully ${newStatus ? 'activated' : 'deactivated'}.`;
      },
      error: (error) => {
        console.error(error);
        this.saving = false;
        this.errorMessage = error.error?.message ||
          'Failed to change client status.';
      }
    });
  }

  goBack(): void {
    this.back.emit();
  }
}
