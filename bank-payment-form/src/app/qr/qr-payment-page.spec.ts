import { registerLocaleData } from '@angular/common';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import localeSrLatn from '@angular/common/locales/sr-Latn';
import { LOCALE_ID } from '@angular/core';
import { ComponentFixture, fakeAsync, TestBed, tick } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap } from '@angular/router';
import { AppConfig } from '../config/app-config';
import { Redirector } from '../payment/redirector';
import { QrPage } from './qr-api.service';
import { POLL_MS, QrPaymentPage, REDIRECT_SECONDS } from './qr-payment-page';

registerLocaleData(localeSrLatn);

const ID = '6c834344-ae26-4a0a-9379-472f50672cf8';
const URL = `https://localhost:8082/bank/qr/${ID}`;
const RETURN = `http://localhost:8084/qr/return?paymentId=${ID}&status=RESERVED`;

function page(overrides: Partial<QrPage> = {}): QrPage {
  return {
    paymentId: ID, merchantName: 'Parking servis d.o.o.', merchantAccount: '265000000000000193',
    amount: 10, currency: 'EUR', amountRsd: 1176.46, exchangeRate: 117.646,
    payload: 'K:PR|V:01|C:1|R:265000000000000193|N:Parking servis d.o.o.|I:RSD1176,46|SF:221',
    qrImage: 'data:image/png;base64,iVBORw0KGgo=', expiresAt: new Date(Date.now() + 600_000).toISOString(),
    status: 'PENDING', redirectUrl: null, ...overrides,
  };
}

describe('QrPaymentPage', () => {
  let fixture: ComponentFixture<QrPaymentPage>;
  let http: HttpTestingController;
  let redirector: jasmine.SpyObj<Redirector>;
  const q = (testId: string) =>
    (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>(`[data-testid="${testId}"]`);

  beforeEach(() => {
    redirector = jasmine.createSpyObj<Redirector>('Redirector', ['go']);
    TestBed.configureTestingModule({
      imports: [QrPaymentPage],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: ActivatedRoute, useValue: { snapshot: { paramMap: convertToParamMap({ paymentId: ID }) } } },
        { provide: Redirector, useValue: redirector },
        { provide: LOCALE_ID, useValue: 'sr-Latn' },
      ],
    });
    TestBed.inject(AppConfig).apply({ bankApiUrl: 'https://localhost:8082' });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('prikazuje QR kod i iznos u dinarima, pa posle uplate vraća kupca na prodavca', fakeAsync(() => {
    fixture = TestBed.createComponent(QrPaymentPage);
    fixture.detectChanges();
    http.expectOne(URL).flush(page());
    fixture.detectChanges();

    expect(q('qr-image')).not.toBeNull();
    expect(q('amount')!.textContent).toContain('1.176,46 RSD');
    expect(q('conversion')!.textContent).toContain('10,00 EUR');

    tick(POLL_MS);
    http.expectOne(URL).flush(page({ status: 'RESERVED', qrImage: null, payload: null, redirectUrl: RETURN }));
    fixture.detectChanges();
    expect(q('result-message')!.textContent).toContain('Plaćanje je uspešno');

    tick(REDIRECT_SECONDS * 1000);
    expect(redirector.go).toHaveBeenCalledOnceWith(RETURN);
  }));

  it('istekao QR: poruka i povratak na prodavca', fakeAsync(() => {
    fixture = TestBed.createComponent(QrPaymentPage);
    fixture.detectChanges();
    http.expectOne(URL).flush(page({ status: 'EXPIRED', qrImage: null, payload: null, redirectUrl: RETURN }));
    fixture.detectChanges();

    expect(q('result-message')!.textContent).toContain('Rok za plaćanje je istekao');
    tick(REDIRECT_SECONDS * 1000);
    expect(redirector.go).toHaveBeenCalled();
  }));
});
