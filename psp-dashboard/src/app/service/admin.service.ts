
import { Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { ApiService } from './api.service';
import { ConfigService } from './config.service';

export interface ClientSummary {
    id: number;
    name: string;
    merchantId: string;
    contactEmail: string;
    successUrl: string;
    failedUrl: string;
    errorUrl: string;
    active: boolean;
    createdAt: string;
}

export interface UpdateClientRequest {
    name: string;
    contactEmail: string;
    successUrl: string;
    failedUrl: string;
    errorUrl: string;
}

export interface RegisterClientRequest {
    name: string;
    contactEmail: string;
    username: string;
}

export interface RegisterClientResponse {
    clientId: number;
    merchantId: string;
    apiKey: string;
    username: string;
    temporaryPassword: string;
}

// Payment methods response
export interface PaymentMethodView {
    code: string;
    name: string;
    available: boolean;
    subscribed: boolean;
    active: boolean;
}

@Injectable({
    providedIn: 'root'
})
export class AdminService {

    constructor(
        private apiService: ApiService,
        private config: ConfigService
    ) { }

    getAllClients(): Observable<ClientSummary[]> {
        return this.apiService.get(this.config.admin_client_url);
    }

    getClientByMerchantId(merchantId: string): Observable<ClientSummary> {
        return this.apiService.get(
            `${this.config.admin_client_url}/${encodeURIComponent(merchantId)}`
        );
    }

    getClientPaymentMethods(id: number): Observable<PaymentMethodView[]> {
        return this.apiService.get(
            `${this.config.admin_client_url}/${id}/payment-methods`
        );
    }

    updateClient(
        merchantId: string,
        request: UpdateClientRequest
    ): Observable<ClientSummary> {
        return this.apiService.put(
            `${this.config.admin_client_url}/${encodeURIComponent(merchantId)}`,
            request
        );
    }

    updateClientStatus(id: number, active: boolean): Observable<ClientSummary> {
        return this.apiService.patch(
            `${this.config.admin_client_url}/${id}/status`,
            { active }
        );
    }

    registerClient(request: RegisterClientRequest): Observable<RegisterClientResponse> {
        return this.apiService.post(
            this.config.admin_client_url,
            request
        );
    }

}
