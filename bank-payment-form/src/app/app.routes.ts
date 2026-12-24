import { Routes } from '@angular/router';
import { InvalidLinkPage } from './payment/invalid-link-page';
import { QrPaymentPage } from './qr/qr-payment-page';
import { PaymentPage } from './payment/payment-page';

export const routes: Routes = [
  { path: 'pay/:paymentId', component: PaymentPage },
  { path: 'qr/:paymentId', component: QrPaymentPage },
  { path: '**', component: InvalidLinkPage },
];
