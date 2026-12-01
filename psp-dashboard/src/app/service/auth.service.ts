import { Injectable } from '@angular/core';
import { HttpHeaders } from '@angular/common/http';
import { ApiService } from './api.service';
import { ConfigService } from './config.service';
import { catchError, map } from 'rxjs/operators';
import { UserService } from './user.service';
import { Router } from '@angular/router';

@Injectable({
  providedIn: 'root'
})
export class AuthService {

  constructor(
    private apiService: ApiService,
    private config: ConfigService,
    private userService: UserService,
    private router: Router
  ) {
  }

  private access_token = null;

  signup(user: any) {
    const signupHeaders = new HttpHeaders({
      'Accept': 'application/json',
      'Content-Type': 'application/json'
    });
    return this.apiService.post(this.config.signup_url, JSON.stringify(user), signupHeaders)
      .pipe(map(() => {
        console.log('Sign up success');
      }));
  }



  login(user: any) {
    const loginHeaders = new HttpHeaders({
      'Accept': 'application/json',
      'Content-Type': 'application/json'
    });
    const body = {
      'username': user.username,
      'password': user.password,
      captchaToken: user.captchaToken
    };
    return this.apiService.post(this.config.login_url, JSON.stringify(body), loginHeaders)
      .pipe(map((res) => {
        console.log('Login success');
        this.access_token = res.accessToken;
        localStorage.setItem("jwt_token", res.accessToken);
        localStorage.setItem("derived_key", res.base64 || '');  // NOVO
        if (res.mustChangePassword) {                            // NOVO
          localStorage.setItem("must_change_password", "true"); // NOVO
        } else {                                                 // NOVO
          localStorage.removeItem("must_change_password");      // NOVO
        }                                                        // NOVO
        return res;
      }));
  }


  logout() {
    const token = this.getToken();
    if (token) {
      this.apiService.post(this.config.logout_url, {}).subscribe({
        next: () => { },
        error: () => { }
      });
    }
    this.clearSession();
    this.router.navigate(['']);
  }
  clearSession() {
    this.userService.currentUser = null;
    localStorage.removeItem("jwt_token");
    localStorage.removeItem("derived_key");          // NOVO
    localStorage.removeItem("must_change_password"); // NOVO
    localStorage.removeItem("currentUser");
    this.access_token = null;
  }

  tokenIsPresent() {
    return !!this.getToken();
  }

  getToken() {
    const token = localStorage.getItem("jwt_token");
    if (token === "null" || token === "undefined") return null;
    return token;
  }

  isLoggedIn() {
    return this.tokenIsPresent();
  }

  changePassword(oldPassword: string, newPassword: string) {
    const body = {
      oldPassword: oldPassword,
      newPassword: newPassword
    };

    return this.apiService.post(
      this.config.change_password_url,
      body,
      undefined,
      'text'
    );
  }

  mustChangePassword(): boolean {
    const currentUser = localStorage.getItem('currentUser');

    if (!currentUser) {
      return false;
    }

    const user = JSON.parse(currentUser);

    return user.mustChangePassword === true;
  }

  getRole(): string | null {
    const currentUser = localStorage.getItem('currentUser');

    if (!currentUser) {
      return null;
    }

    const user = JSON.parse(currentUser);

    return user.role;
  }
}