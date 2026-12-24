import { Routes } from '@angular/router';
import { authGuard } from './core/auth.guard';
import { HomePage } from './pages/home-page';
import { LoginPage } from './pages/login-page';
import { PayPage } from './pages/pay-page';

export const routes: Routes = [
  { path: '', component: HomePage, canActivate: [authGuard] },
  { path: 'prijava', component: LoginPage },
  { path: 'plati', component: PayPage, canActivate: [authGuard] },
  { path: '**', redirectTo: '' },
];
