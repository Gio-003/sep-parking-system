import { registerLocaleData } from '@angular/common';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import localeSrLatn from '@angular/common/locales/sr-Latn';
import { LOCALE_ID } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { AppConfig } from '../config/app-config';
import { QrPreview } from '../core/bank-api.service';
import { SessionService } from '../core/session';
import { PayPage } from './pay-page';

registerLocaleData(localeSrLatn);

const API = 'https://localhost:8082/bank/mobile';
const PAYLOAD = 'K:PR|V:01|C:1|R:265000000000000193|N:Parking servis d.o.o.|I:RSD1176,46|SF:221|RO:97...';
const PREVIEW: QrPreview = {
  paymentId: '6c834344-ae26-4a0a-9379-472f50672cf8', recipientName: 'Parking servis d.o.o.',
  recipientAccount: '265000000000000193', amountRsd: 1176.46, originalAmount: 10, originalCurrency: 'EUR',
  paymentCode: '221', purpose: 'Plaćanje porudžbine', reference: '97123', expiresAt: '2026-12-02T10:15:00Z',
  payerAccount: '265000000000010178', availableBalance: 100000,
};

describe('PayPage', () => {
  let fixture: ComponentFixture<PayPage>;
  let http: HttpTestingController;
  const el = () => fixture.nativeElement as HTMLElement;
  const q = (testId: string) => el().querySelector<HTMLElement>(`[data-testid="${testId}"]`);

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [PayPage],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(),
        { provide: LOCALE_ID, useValue: 'sr-Latn' }],
    });
    TestBed.inject(AppConfig).apply({ bankApiUrl: 'https://localhost:8082' });
    TestBed.inject(SessionService).set({
      token: 'jwt', expiresAt: new Date(Date.now() + 600_000).toISOString(), fullName: 'Petar Petrović',
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(PayPage);
    fixture.detectChanges();
  });

  afterEach(() => {
    http.verify();
    TestBed.inject(SessionService).clear();
  });

  function scanPasted(): void {
    const textarea = q('pasted') as HTMLTextAreaElement;
    textarea.value = PAYLOAD;
    textarea.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    q('check')!.click();
  }

  it('skeniran kod: banka ga proverava, klijent vidi primaoca i iznos i plaća', () => {
    scanPasted();
    const preview = http.expectOne(`${API}/qr/preview`);
    expect(preview.request.body).toEqual({ payload: PAYLOAD });
    expect(preview.request.headers.get('Authorization')).toBe('Bearer jwt');
    preview.flush(PREVIEW);
    fixture.detectChanges();

    expect(q('recipient')!.textContent).toContain('Parking servis d.o.o.');
    expect(q('amount')!.textContent).toContain('1.176,46 RSD');

    q('pay')!.click();
    q('pay')!.click(); // dupli klik
    fixture.detectChanges();
    const pay = http.expectOne(`${API}/qr/pay`);
    expect(pay.request.body).toEqual({ paymentId: PREVIEW.paymentId });
    pay.flush({ paymentId: PREVIEW.paymentId, status: 'RESERVED', message: 'Plaćanje je uspešno',
      amountRsd: 1176.46, globalTransactionId: 'g' });
    fixture.detectChanges();

    expect(q('result')!.textContent).toContain('Plaćanje je uspešno');
  });

  it('neispravan ili istekao kod: poruka banke i ponovno skeniranje', () => {
    scanPasted();
    http.expectOne(`${API}/qr/preview`).flush(
      { status: 410, message: 'Rok za plaćanje je istekao' }, { status: 410, statusText: 'Gone' });
    fixture.detectChanges();

    expect(q('error')!.textContent).toContain('Rok za plaćanje je istekao');
    expect(q('camera')).not.toBeNull();
  });
});
