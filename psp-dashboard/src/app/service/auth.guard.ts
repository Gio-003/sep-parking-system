import { Injectable } from '@angular/core';
import {
    CanActivate,
    Router,
    ActivatedRouteSnapshot,
    RouterStateSnapshot
} from '@angular/router';

import { AuthService } from './auth.service';

@Injectable({ providedIn: 'root' })
export class AuthGuard implements CanActivate {

    constructor(
        private authService: AuthService,
        private router: Router
    ) { }

    canActivate(
        route: ActivatedRouteSnapshot,
        state: RouterStateSnapshot
    ): boolean {

        console.log('AuthGuard executed!');
        console.log('Current URL:', state.url);
        console.log('Token exists:', this.authService.tokenIsPresent());
        console.log('Must change password:', this.authService.mustChangePassword());

        // Provera da li korisnik poseduje token
        if (!this.authService.tokenIsPresent()) {
            this.router.navigate(['/']);
            return false;
        }

        // Provera obavezne promene lozinke
        if (
            this.authService.mustChangePassword() &&
            state.url !== '/change-password'
        ) {
            this.router.navigate(['/change-password']);
            return false;
        }

        return true;
    }
}