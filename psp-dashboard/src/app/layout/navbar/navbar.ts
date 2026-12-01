
import { Component } from '@angular/core';
import { UserService } from '../../service/user.service';
import { AuthService } from '../../service/auth.service';
import { Router } from '@angular/router';
import { CommonModule } from '@angular/common';

@Component({
  selector: 'app-navbar',
  imports: [CommonModule],
  templateUrl: './navbar.html',
  standalone: true,
  styleUrl: './navbar.css',
})
export class Navbar {

  showMenu = false;

  constructor(
    private router: Router,
    private userService: UserService,
    private authService: AuthService,
  ) { }

  toggleMenu(): void {
    this.showMenu = !this.showMenu;
  }

  closeMenu(): void {
    this.showMenu = false;
  }

  userName(): string {
    const user = this.userService.currentUser;
    return user?.username ?? '';
  }

  hasSignedIn(): boolean {
    return !!this.userService.currentUser;
  }

  goHome(): void {
    this.router.navigate(['/home']);
    this.closeMenu();
  }

  goToClients(): void {
    this.router.navigate(['/clients-view']);
    this.closeMenu();
  }

  goToDetails(): void {
    this.router.navigate(['/client-view']);
    this.closeMenu();
  }

  logout(): void {
    this.closeMenu();
    this.authService.logout();
    this.router.navigate(['/']);
  }

  userRole(): string | null {
    return this.authService.getRole();
  }
}
