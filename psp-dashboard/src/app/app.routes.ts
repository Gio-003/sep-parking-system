import { Routes } from '@angular/router';
import { Home } from './layout/home/home';
import { Login } from './auth/login/login';
import { ChangePassword } from './auth/change-password/change-password';
import { Navbar } from './layout/navbar/navbar';
import { RoleGuard } from './service/role.guard';
import { AuthGuard } from './service/auth.guard';
import { GuestGuard } from './service/guest.guard';
import { ClientsView } from './admin/clients-view/clients-view';
import { AddClient } from './admin/add-client/add-client';
import { ClientView} from './client/client-view/client-view';


export const routes: Routes = [
    { path: 'home', component: Home, canActivate: [AuthGuard] },
    { path: '', component: Login, canActivate: [GuestGuard] },
    { path: 'change-password', component: ChangePassword, canActivate: [AuthGuard] },
    { path: 'navbar', component: Navbar },
    { path: 'clients-view', component: ClientsView, canActivate: [RoleGuard], data: { roles: ['SUPER_ADMIN']} },
    { path: 'add-client', component: AddClient, canActivate: [RoleGuard], data: { roles: ['SUPER_ADMIN']} },
    { path: 'client-view', component: ClientView },
];
