import { Injectable } from '@angular/core';
import { ApiService } from './api.service';
import { ConfigService } from './config.service';
import { map } from 'rxjs/operators';
import { BehaviorSubject } from 'rxjs';

@Injectable({
  providedIn: 'root'
})
export class UserService {

  private currentUserSubject = new BehaviorSubject<any>(null);
  currentUser$ = this.currentUserSubject.asObservable();

  currentUser!: any;

  constructor(
    private apiService: ApiService,
    private config: ConfigService
  ) {
    const stored = localStorage.getItem('currentUser');

    if (stored) {
      const user = JSON.parse(stored);
      this.currentUser = user;
      this.currentUserSubject.next(user);
    }
  }

  getMyInfo() {
    return this.apiService.get(this.config.whoami_url)
      .pipe(
        map(user => {
          this.currentUser = user;
          this.currentUserSubject.next(user);

          localStorage.setItem('currentUser', JSON.stringify(user));

          return user;
        })
      );
  }

  getAll() {
    return this.apiService.get(this.config.users_url);
  }

  isLoggedIn(): boolean {
    return !!this.currentUser;
  }

  getUserProfile(userId: number, viewerId: number) {
    return this.apiService.get(`${this.config.user_profile_url}/${userId}?viewerId=${viewerId}`);
  }

  getCurrentUser(): any {
    return this.currentUser;
  }

  getCurrentUserId(): number | null {
    return this.currentUser?.id ?? null;
  }
}