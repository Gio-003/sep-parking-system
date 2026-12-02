import { Routes } from '@angular/router';
import { InvalidLinkPage } from './payment/invalid-link-page';
import { PaymentPage } from './payment/payment-page';

export const routes: Routes = [
  { path: 'pay/:paymentId', component: PaymentPage },
  { path: '**', component: InvalidLinkPage },
];
