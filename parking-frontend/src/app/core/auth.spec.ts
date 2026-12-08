import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { AppConfig } from '../config/app-config';
import { safeReturnUrl } from './auth.guard';
import { authInterceptor } from './auth.interceptor';
import { AuthService } from './auth.service';

const API = 'http://localhost:8085';
const USER = { id: 1, email: 'ana@example.com', fullName: 'Ana Anić', notifyBeforeMinutes: 5 };

describe('prijava', () => {
  let http: HttpTestingController;
  let auth: AuthService;

  beforeEach(() => {
    sessionStorage.clear();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    TestBed.inject(AppConfig).apply({ parkingApiUrl: API });
    http = TestBed.inject(HttpTestingController);
    auth = TestBed.inject(AuthService);
  });

  afterEach(() => {
    http.verify();
    sessionStorage.clear();
  });

  function loginAs(expiresInMs = 60 * 60 * 1000): void {
    auth.login(' ana@example.com ', 'Lozinka123').subscribe();
    const req = http.expectOne(`${API}/api/auth/login`);
    expect(req.request.body).toEqual({ email: 'ana@example.com', password: 'Lozinka123' });
    expect(req.request.headers.has('Authorization')).toBeFalse();
    req.flush({ accessToken: 'jwt-token', expiresAt: new Date(Date.now() + expiresInMs).toISOString(), user: USER });
  }

  it('posle prijave token ide samo ka parking API-ju', () => {
    loginAs();
    const client = TestBed.inject(HttpClient);

    client.get(`${API}/api/vehicles`).subscribe();
    client.get('http://drugi-sajt.example/api/x').subscribe();

    expect(http.expectOne(`${API}/api/vehicles`).request.headers.get('Authorization')).toBe('Bearer jwt-token');
    expect(http.expectOne('http://drugi-sajt.example/api/x').request.headers.has('Authorization')).toBeFalse();
    expect(auth.user()?.fullName).toBe('Ana Anić');
  });

  it('istekao token se ne koristi', () => {
    loginAs(-1000);

    expect(auth.token()).toBeNull();
    expect(auth.loggedIn()).toBeFalse();
    expect(sessionStorage.getItem('parking.auth')).toBeNull();
  });

  it('401 odjavljuje korisnika i vodi na prijavu', () => {
    loginAs();
    const router = TestBed.inject(Router);
    spyOn(router, 'navigate').and.resolveTo(true);

    TestBed.inject(HttpClient).get(`${API}/api/sessions/active`).subscribe({ error: () => undefined });
    http.expectOne(`${API}/api/sessions/active`).flush({ message: 'Potrebna je prijava' }, { status: 401, statusText: '' });

    expect(auth.loggedIn()).toBeFalse();
    expect(router.navigate).toHaveBeenCalledWith(['/prijava'], jasmine.any(Object));
  });

  it('povratak posle prijave samo na unutrašnju putanju', () => {
    expect(safeReturnUrl('/placanje/uspeh?merchantOrderId=ORD-1')).toBe('/placanje/uspeh?merchantOrderId=ORD-1');
    expect(safeReturnUrl('https://zli.example')).toBe('/sesije');
    expect(safeReturnUrl('//zli.example')).toBe('/sesije');
    expect(safeReturnUrl('/\\zli.example')).toBe('/sesije');
    expect(safeReturnUrl(undefined)).toBe('/sesije');
  });
});
