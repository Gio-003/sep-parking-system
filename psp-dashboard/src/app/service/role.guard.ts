import { Injectable } from '@angular/core';
import { ActivatedRouteSnapshot, CanActivate, Router, RouterStateSnapshot } from '@angular/router';
import { UserService } from '../service/user.service';
import { AuthService } from '../service/auth.service';

@Injectable({
  providedIn: 'root'
})
export class RoleGuard implements CanActivate {

  constructor(
    private userService: UserService,
    private router: Router,
    private authService: AuthService
  ) { }

  canActivate(route: ActivatedRouteSnapshot,  state: RouterStateSnapshot): boolean {
    const expectedRoles = route.data['roles'];

    if (!this.authService.tokenIsPresent()) {
      this.router.navigate(['/login']);
      return false;
    }

    if (localStorage.getItem('must_change_password') === 'true'
                && state.url !== '/change-password') {
            this.router.navigate(['/change-password']);
            return false;
        }

    // Pokušaj prvo iz currentUser, pa fallback na localStorage, pa na token
    const role = this.getUserRole();

    if (!role) {
      this.router.navigate(['/login']);
      return false;
    }

    if (!expectedRoles.includes(role)) {
      this.router.navigate(['/']);
      return false;
    }

    return true;
  }

  private getUserRole(): string | null {
    // 1. Iz memorije
    if (this.userService.currentUser?.role) {
      return this.userService.currentUser.role;
    }

    // 2. Iz localStorage (currentUser)
    const stored = localStorage.getItem('currentUser');
    if (stored) {
      try {
        const parsed = JSON.parse(stored);
        if (parsed?.role) return parsed.role;
      } catch {}
    }

    // 3. Iz JWT tokena (fallback pri refreshu)
    const token = this.authService.getToken();
    if (token) {
      try {
        const payload = JSON.parse(atob(token.split('.')[1]));
        // Spring Security čuva role u "sub" ili custom claim-u
        // Proveri šta tvoj backend stavlja u token
        return payload.role || null;
      } catch {}
    }

    return null;
  }
}