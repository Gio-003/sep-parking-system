import { registerLocaleData } from '@angular/common';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import localeSrLatn from '@angular/common/locales/sr-Latn';
import { LOCALE_ID } from '@angular/core';
import { ComponentFixture, fakeAsync, TestBed, tick } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { AppConfig } from '../config/app-config';
import { Order } from '../core/api.models';
import { PaymentResultPage, POLL_MS } from './payment-result-page';

registerLocaleData(localeSrLatn);

const API = 'http://localhost:8085';
const ID = 'ORD-2026-7KQ2M9XA4BFD';
const URL = `${API}/api/orders/${ID}`;

function order(overrides: Partial<Order> = {}): Order {
  return {
    merchantOrderId: ID, type: 'NEW', status: 'PENDING', finalStatus: false, statusReason: null,
    zoneId: 1, zoneCode: 'Z1', zoneName: 'Zona 1 (crvena)', vehicleId: 7, registration: 'BG 123-AB',
    durationMinutes: 60, amount: 120, currency: 'RSD', paymentPageUrl: null, pspExpiresAt: null,
    pspTransactionId: null, paymentMethod: null, globalTransactionId: null, sessionId: null, sessionEndAt: null,
    createdAt: '2026-12-02T10:00:00Z', updatedAt: '2026-12-02T10:00:00Z',
    ...overrides,
  };
}

describe('PaymentResultPage', () => {
  let fixture: ComponentFixture<PaymentResultPage>;
  let http: HttpTestingController;
  const q = (testId: string) =>
    (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>(`[data-testid="${testId}"]`);

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [PaymentResultPage],
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: LOCALE_ID, useValue: 'sr-Latn' },
      ],
    });
    TestBed.inject(AppConfig).apply({ parkingApiUrl: API });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  function create(merchantOrderId: string | undefined = ID): void {
    fixture = TestBed.createComponent(PaymentResultPage);
    fixture.componentRef.setInput('merchantOrderId', merchantOrderId);
    fixture.detectChanges();
  }

  it('dok webhook ne stigne prikazuje obradu i ponovo pita backend', fakeAsync(() => {
    create();
    http.expectOne(URL).flush(order());
    fixture.detectChanges();
    expect(q('processing')).not.toBeNull();

    tick(POLL_MS);
    http.expectOne(URL).flush(order({ status: 'PAID', finalStatus: true, sessionId: 5,
      sessionEndAt: '2026-12-02T11:01:00Z' }));
    fixture.detectChanges();

    expect(q('paid')).not.toBeNull();
    expect(q('amount')!.textContent).toContain('120,00 RSD');
    expect(q('session-end')).not.toBeNull();
    tick(POLL_MS * 3);
    http.expectNone(URL); // posle ishoda nema više upita
  }));

  it('status se čita iz backend-a, ne iz adrese', () => {
    // npr. kupac je ručno promenio /placanje/uspeh u /placanje/neuspeh ili obrnuto
    create();
    http.expectOne(URL).flush(order({ status: 'FAILED', finalStatus: true, statusReason: 'Plaćanje je odbijeno' }));
    fixture.detectChanges();

    expect(q('failed')!.textContent).toContain('Plaćanje je odbijeno');
    expect(q('paid')).toBeNull();
    expect(q('retry')).not.toBeNull();
  });

  it('uspešno plaćanje bez aktivacije: poruka o povraćaju', () => {
    create();
    http.expectOne(URL).flush(order({ status: 'REFUND_PENDING', finalStatus: true,
      statusReason: 'Vozilo BG 123-AB već ima aktivnu parking sesiju. Iznos će biti vraćen.' }));
    fixture.detectChanges();

    expect(q('refund')!.textContent).toContain('Iznos će biti vraćen');
  });

  it('nepostojeća porudžbina', () => {
    create();
    http.expectOne(URL).flush({ status: 404, message: 'Porudžbina ne postoji' }, { status: 404, statusText: '' });
    fixture.detectChanges();

    expect(q('not-found')).not.toBeNull();
  });
});
