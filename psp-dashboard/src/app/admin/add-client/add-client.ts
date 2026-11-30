import { Component } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Router } from '@angular/router';
import {
  ClientService,
  RegisterClientRequest,
  RegisterClientResponse
} from '../../service/client.service';

@Component({
  selector: 'app-add-client',
  imports: [CommonModule, FormsModule],
  templateUrl: './add-client.html',
  styleUrl: './add-client.css',
})
export class AddClient {

  name: string = '';
  username: string = '';
  contactEmail: string = '';

  loading: boolean = false;
  errorMessage: string = '';

  registeredClient: RegisterClientResponse | null = null;

  constructor(private clientService: ClientService, private router: Router) { }

  registerClient(): void {

    this.errorMessage = '';

    if (!this.name.trim() || !this.username.trim() || !this.contactEmail.trim()) {
      this.errorMessage = 'All fields are required.';
      return;
    }

    const request: RegisterClientRequest = {
      name: this.name.trim(),
      username: this.username.trim(),
      contactEmail: this.contactEmail.trim()
    };

    this.loading = true;

    this.clientService.registerClient(request).subscribe({

      next: (response: RegisterClientResponse) => {

        this.registeredClient = response;
        this.loading = false;

        // Očisti formu
        this.name = '';
        this.username = '';
        this.contactEmail = '';

      },

      error: (error) => {

        console.error('Error registering client:', error);

        this.loading = false;

        this.errorMessage =
          error.error?.message ||
          'An error occurred while registering the client.';

      }

    });
  }

  copyToClipboard(value: string): void {
    navigator.clipboard.writeText(value);
  }

  addAnotherClient(): void {
    this.registeredClient = null;
    this.errorMessage = '';
  }

  showClients(): void {
    this.router.navigate(['/clients-view']);
  }
}