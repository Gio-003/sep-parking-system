import { Routes } from '@angular/router';
import { LoginPage } from './auth/login-page';
import { RegisterPage } from './auth/register-page';
import { authGuard, guestGuard } from './core/auth.guard';
import { HistoryPage } from './history/history-page';
import { NotFoundPage } from './not-found-page';
import { NewParkingPage } from './parking/new-parking-page';
import { PaymentResultPage } from './payment/payment-result-page';
import { ProfilePage } from './profile/profile-page';
import { ActiveSessionsPage } from './sessions/active-sessions-page';
import { ExtendSessionPage } from './sessions/extend-session-page';
import { SessionDetailPage } from './sessions/session-detail-page';
import { VehiclesPage } from './vehicles/vehicles-page';
import { ZonesPage } from './zones/zones-page';

/**
 * /placanje/uspeh|neuspeh|greska su successUrl, failedUrl i errorUrl parkinga u PSP-u. Služe
 * samo za prikaz: status se uvek čita iz parking-backend-a, nikad iz adrese.
 */
export const routes: Routes = [
  { path: '', pathMatch: 'full', redirectTo: 'sesije' },
  { path: 'prijava', component: LoginPage, canActivate: [guestGuard], title: 'Prijava' },
  { path: 'registracija', component: RegisterPage, canActivate: [guestGuard], title: 'Registracija' },
  { path: 'zone', component: ZonesPage, title: 'Zone i cene' },
  { path: 'parkiranje', component: NewParkingPage, canActivate: [authGuard], title: 'Novo parkiranje' },
  { path: 'sesije', component: ActiveSessionsPage, canActivate: [authGuard], title: 'Aktivno parkiranje' },
  { path: 'sesije/:id', component: SessionDetailPage, canActivate: [authGuard], title: 'Parkiranje' },
  { path: 'sesije/:id/produzenje', component: ExtendSessionPage, canActivate: [authGuard], title: 'Produženje' },
  { path: 'vozila', component: VehiclesPage, canActivate: [authGuard], title: 'Vozila' },
  { path: 'profil', component: ProfilePage, canActivate: [authGuard], title: 'Profil' },
  { path: 'istorija', component: HistoryPage, canActivate: [authGuard], title: 'Istorija' },
  { path: 'placanje/uspeh', component: PaymentResultPage, canActivate: [authGuard], data: { kind: 'success' } },
  { path: 'placanje/neuspeh', component: PaymentResultPage, canActivate: [authGuard], data: { kind: 'failed' } },
  { path: 'placanje/greska', component: PaymentResultPage, canActivate: [authGuard], data: { kind: 'error' } },
  { path: '**', component: NotFoundPage },
];
