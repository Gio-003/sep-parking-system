import { Routes } from '@angular/router';
import { Home } from './layout/home/home';
import { Login } from './auth/login/login';
import { ChangePassword } from './auth/change-password/change-password';
import { Navbar } from './layout/navbar/navbar';
import { Registration } from './auth/registration/registration';
import { RoleGuard } from './service/role.guard';
import { AuthGuard } from './service/auth.guard';
import { GuestGuard } from './service/guest.guard';


export const routes: Routes = [
    { path: 'home', component: Home, canActivate: [AuthGuard] },
    { path: '', component: Login, canActivate: [GuestGuard] },
    { path: 'change-password', component: ChangePassword },
    { path: 'navbar', component: Navbar },
    { path: 'registration', component: Registration },
];
