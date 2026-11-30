
import { Component, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { ClientService, ClientSummary } from '../../service/client.service';
import { ClientDetails } from '../client-details/client-details';
import { Router } from '@angular/router';

@Component({
  selector: 'app-clients-view',
  standalone: true,
  imports: [CommonModule, ClientDetails],
  templateUrl: './clients-view.html',
  styleUrl: './clients-view.css',
})
export class ClientsView implements OnInit {

  clients: ClientSummary[] = [];

  loading = false;
  errorMessage = '';

  selectedMerchantId: string | null = null;

  constructor(
    private clientService: ClientService,
    private router: Router
  ) { }

  ngOnInit(): void {
    this.loadClients();
  }

  loadClients(): void {
    this.loading = true;
    this.errorMessage = '';

    this.clientService.getAllClients().subscribe({
      next: (clients) => {
        this.clients = clients;
        this.loading = false;
      },
      error: (error) => {
        console.error(error);
        this.errorMessage = 'Failed to load clients.';
        this.loading = false;
      }
    });
  }

  openClientDetails(merchantId: string): void {
    this.selectedMerchantId = merchantId;
  }

  closeClientDetails(): void {
    this.selectedMerchantId = null;
    this.loadClients();
  }


  showAddClient = false;

  openAddClient(): void {
    this.router.navigate(['/add-client']);
  }
}
