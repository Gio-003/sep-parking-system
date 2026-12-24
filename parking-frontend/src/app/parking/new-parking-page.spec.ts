import { registerLocaleData } from '@angular/common';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import localeSrLatn from '@angular/common/locales/sr-Latn';
import { LOCALE_ID } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { AppConfig } from '../config/app-config';
import { Vehicle, Zone, ZoneQuote } from '../core/api.models';
import { Redirector } from '../core/redirector';
import { NewParkingPage } from './new-parking-page';

registerLocaleData(localeSrLatn);

const API = 'http://localhost:8085';
const ZONE: Zone = {
  id: 1, code: 'Z1', name: 'Zona 1 (crvena)', description: null, currency: 'RSD',
  minDurationMinutes: 30, maxDurationMinutes: 60, durationStepMinutes: 30,
  billingHours: 'pon–sub 07:00–21:00',
  extensionAllowed: false, maxExtensions: 0, priceRules: [], billingNow: true,
};
const VEHICLE: Vehicle = { id: 7, registration: 'BG123AB', displayRegistration: 'BG 123-AB', label: null };
const QUOTE: ZoneQuote = {
  zoneId: 1, currency: 'RSD', calculatedAt: '2026-12-02T10:00:00Z', unavailableReason: null,
  options: [
    { durationMinutes: 30, amount: 60, endAt: '2026-12-02T10:30:00Z' },
    { durationMinutes: 60, amount: 120, endAt: '2026-12-02T11:00:00Z' },
  ],
};
const PSP_URL = 'http://localhost:4202/checkout/3f1c2b9e-6a0d-4c1e-9a43-5b2f0c7d8e11';

describe('NewParkingPage', () => {
  let fixture: ComponentFixture<NewParkingPage>;
  let http: HttpTestingController;
  let redirector: jasmine.SpyObj<Redirector>;

  const el = () => fixture.nativeElement as HTMLElement;
  const q = (testId: string) => el().querySelector<HTMLElement>(`[data-testid="${testId}"]`);
  const payButton = () => q('pay') as HTMLButtonElement;
  const option = (minutes: number) =>
    el().querySelector<HTMLButtonElement>(`button[data-duration="${minutes}"]`)!;

  beforeEach(() => {
    redirector = jasmine.createSpyObj<Redirector>('Redirector', ['go']);
    TestBed.configureTestingModule({
      imports: [NewParkingPage],
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: Redirector, useValue: redirector },
        { provide: LOCALE_ID, useValue: 'sr-Latn' },
      ],
    });
    TestBed.inject(AppConfig).apply({ parkingApiUrl: API });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    fixture.destroy();
    http.verify();
  });

  /** Stranica sa ?zona=1: zone, vozila i ponuda učitani. */
  function open(quote: ZoneQuote = QUOTE): void {
    fixture = TestBed.createComponent(NewParkingPage);
    fixture.componentRef.setInput('zona', '1');
    fixture.detectChanges();
    http.expectOne(`${API}/api/zones`).flush([ZONE]);
    http.expectOne(`${API}/api/vehicles`).flush([VEHICLE]);
    http.expectOne(`${API}/api/zones/1/quote`).flush(quote);
    fixture.detectChanges();
  }

  it('prikazuje trajanja sa cenama sa servera; plaćanje tek kad je trajanje izabrano', () => {
    open();

    expect(option(30).textContent).toContain('60,00 RSD');
    expect(option(60).textContent).toContain('120,00 RSD');
    expect(payButton().disabled).toBeTrue();

    option(60).click();
    fixture.detectChanges();

    expect(q('amount')!.textContent).toContain('120,00 RSD');
    expect(payButton().disabled).toBeFalse();
    expect(payButton().textContent).toContain('Plati 120,00 RSD');
  });

  it('šalje izabranu cenu kao expectedAmount i preusmerava na PSP', () => {
    open();
    option(30).click();
    fixture.detectChanges();

    payButton().click();
    payButton().click(); // dupli klik
    fixture.detectChanges();

    const req = http.expectOne(`${API}/api/orders`);
    expect(req.request.body).toEqual({ zoneId: 1, vehicleId: 7, durationMinutes: 30, expectedAmount: 60 });
    expect(payButton().disabled).toBeTrue();
    req.flush({ merchantOrderId: 'ORD-2026-AAAA', paymentPageUrl: PSP_URL, status: 'PENDING' });
    fixture.detectChanges();

    expect(redirector.go).toHaveBeenCalledOnceWith(PSP_URL);
    expect(q('leaving')).not.toBeNull();
  });

  it('ne preusmerava na adresu koja nije http(s)', () => {
    open();
    option(30).click();
    fixture.detectChanges();
    payButton().click();
    http.expectOne(`${API}/api/orders`).flush({ paymentPageUrl: 'javascript:alert(1)' });
    fixture.detectChanges();

    expect(redirector.go).not.toHaveBeenCalled();
    expect(q('error')).not.toBeNull();
  });

  it('promenjena cena (409): poruka, nova ponuda i ponovna potvrda', () => {
    open();
    option(60).click();
    fixture.detectChanges();
    payButton().click();
    http.expectOne(`${API}/api/orders`).flush(
      { status: 409, message: 'Cena se u međuvremenu promenila: nova cena je 150.00 RSD.' },
      { status: 409, statusText: 'Conflict' },
    );
    http.expectOne(`${API}/api/zones/1/quote`).flush({
      ...QUOTE,
      options: [{ durationMinutes: 60, amount: 150, endAt: '2026-12-02T11:00:00Z' }],
    });
    fixture.detectChanges();

    expect(q('error')!.textContent).toContain('nova cena je 150.00 RSD');
    expect(payButton().disabled).toBeTrue(); // mora ponovo da izabere
    expect(option(60).textContent).toContain('150,00 RSD');
    expect(redirector.go).not.toHaveBeenCalled();
  });

  it('PSP nedostupan (503): može ponovo', () => {
    open();
    option(30).click();
    fixture.detectChanges();
    payButton().click();
    http.expectOne(`${API}/api/orders`).flush(
      { status: 503, message: 'Servis za plaćanje trenutno nije dostupan.' },
      { status: 503, statusText: '' },
    );
    fixture.detectChanges();

    expect(q('error')!.textContent).toContain('nije dostupan');
    expect(payButton().disabled).toBeFalse();
  });
});
