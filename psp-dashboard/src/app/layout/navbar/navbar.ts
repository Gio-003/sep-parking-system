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

  notifications: Notification[] = [];
  unreadCount = 0;

  showNotifications = false;
  showMenu = false;

  toggleMenu(): void {
    this.showMenu = !this.showMenu;
  }

  closeMenu(): void {
    this.showMenu = false;
  }


  constructor(
    private router: Router,
    private userService: UserService,
    private authService: AuthService,
  ) { }

  ngOnInit(): void {
    this.userService.currentUser$
      .subscribe(user => {
        if (!user) return;
        
      });
  }


  goToLogin(): void {
    this.router.navigate(['/login']);
  }

  goToSignup(): void {
    this.router.navigate(['/signup']);
  }

  goToGroups(): void {
    this.router.navigate(['/group/all']);
    this.closeMenu();
  }

  goToProfile(): void {
    const user = this.userService.currentUser;

    if (!user) return;

    this.router.navigate(['/profile', user.id]);
    this.closeMenu();
  }

  userName() {
    const user = this.userService.currentUser;
    return user.username;
  }

  hasSignedIn() {
    return !!this.userService.currentUser;
  }

  goHome(): void {
    this.router.navigate(['/']);
  }

  goToMessages(): void {
    this.router.navigate(['/messages']);
    this.closeMenu();
  }

  logout() {
    this.router.navigate(['/']);
    this.authService.logout();
    this.closeMenu();
  }
}