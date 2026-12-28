import { registerLocaleData } from '@angular/common';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import localeSrLatn from '@angular/common/locales/sr-Latn';
import { LOCALE_ID } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { AppConfig } from '../config/app-config';
import { Session } from '../core/api.models';
import { ActiveSessionsPage } from './active-sessions-page';

registerLocaleData(localeSrLatn);

const API = 'http://localhost:8085';

function session(overrides: Partial<Session> = {}): Session {
  return {
    id: 5, status: 'ACTIVE', zoneId: 2, zoneCode: 'Z2', zoneName: 'Zona 2', vehicleId: 7,
    registration: 'BG 123-AB', startAt: '2026-12-02T10:00:00Z', endAt: '2026-12-02T11:00:00Z',
    extensionCount: 0, canExtend: true, amountPaid: 90, currency: 'RSD', remainingSeconds: 3600,
    ...overrides,
  };
}

describe('ActiveSessionsPage', () => {
  let fixture: ComponentFixture<ActiveSessionsPage>;
  let http: HttpTestingController;
  const el = () => fixture.nativeElement as HTMLElement;
  const q = (testId: string) => el().querySelector<HTMLElement>(`[data-testid="${testId}"]`);

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [ActiveSessionsPage],
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: LOCALE_ID, useValue: 'sr-Latn' },
      ],
    });
    TestBed.inject(AppConfig).apply({ parkingApiUrl: API });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(ActiveSessionsPage);
    fixture.detectChanges();
  });

  afterEach(() => {
    fixture.destroy();
    http.verify();
  });

  it('dugme Produži samo kad canExtend', () => {
    http.expectOne(`${API}/api/sessions/active`).flush([
      session({ id: 5, canExtend: true }),
      session({ id: 6, canExtend: false, registration: 'BG 999-ZZ' }),
    ]);
    fixture.detectChanges();

    const cards = el().querySelectorAll('.session');
    expect(cards[0].querySelector('[data-testid="extend"]')).not.toBeNull();
    expect(cards[1].querySelector('[data-testid="extend"]')).toBeNull();
  });

  it('GRACE na listi prikazuje Produženje u obradi', () => {
    http.expectOne(`${API}/api/sessions/active`).flush([
      session({ status: 'GRACE', canExtend: false, remainingSeconds: 0 }),
    ]);
    fixture.detectChanges();

    expect(q('grace')!.textContent).toContain('Produženje u obradi');
    expect(q('extend')).toBeNull();
    expect(q('remaining')).toBeNull();
  });
});
