import { Routes } from '@angular/router';
import { CheckoutPage } from './checkout/checkout-page';
import { InvalidLinkPage } from './checkout/invalid-link-page';

export const routes: Routes = [
  { path: 'checkout/:pspTransactionId', component: CheckoutPage },
  { path: '**', component: InvalidLinkPage },
];
