
import { Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { ApiService } from './api.service';
import { ConfigService } from './config.service';

export interface PaymentMethodView {
    code: string;
    name: string;
    available: boolean;
    subscribed: boolean;
    active: boolean;
}

export interface UpdatePaymentMethodStatusRequest {
    active: boolean;
}

export interface UpdateClientRequest {
    name: string;
    contactEmail: string;
    successUrl: string;
    failedUrl: string;
    errorUrl: string;
}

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

@Injectable({
    providedIn: 'root'
})
export class ClientPaymentMethodService {

    constructor(
        private apiService: ApiService,
        private config: ConfigService
    ) { }

    list(): Observable<PaymentMethodView[]> {
        return this.apiService.get(
            this.config.client_payment_methods_url
        );
    }

    subscribe(code: string): Observable<PaymentMethodView> {
        return this.apiService.post(
            `${this.config.client_payment_methods_url}/${encodeURIComponent(code.toUpperCase())}`,
            {}
        );
    }

    setActive(
        code: string,
        active: boolean
    ): Observable<PaymentMethodView> {

        const request: UpdatePaymentMethodStatusRequest = {
            active
        };

        return this.apiService.patch(
            `${this.config.client_payment_methods_url}/${encodeURIComponent(code.toUpperCase())}/active`,
            request
        );
    }

    update(
        merchantId: string,
        request: UpdateClientRequest
    ): Observable<ClientSummary> {
        return this.apiService.put(
            `${this.config.client_payment_methods_url}/${encodeURIComponent(merchantId)}`,
            request
        );
    }

    getMyInfo(): Observable<ClientSummary> {
        return this.apiService.get(
            `${this.config.client_payment_methods_url}/me`
        );
    }

}
