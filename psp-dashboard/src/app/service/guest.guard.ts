import { Injectable } from '@angular/core';
import { CanActivate, Router } from '@angular/router';
import { AuthService } from './auth.service';
import { UserService } from '../service/user.service';

@Injectable({ providedIn: 'root' })
export class GuestGuard implements CanActivate {

    constructor(
        private authService: AuthService,
        private router: Router,
        private userService: UserService,
    ) { }

    canActivate(): boolean {

        if (this.authService.tokenIsPresent()) {
            this.router.navigate(['/home']);
            return false;
        }

        return true;
    }
}