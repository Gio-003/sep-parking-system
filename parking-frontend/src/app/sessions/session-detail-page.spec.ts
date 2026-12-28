import { registerLocaleData } from '@angular/common';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import localeSrLatn from '@angular/common/locales/sr-Latn';
import { LOCALE_ID } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { AppConfig } from '../config/app-config';
import { SessionDetail } from '../core/api.models';
import { SessionDetailPage } from './session-detail-page';

registerLocaleData(localeSrLatn);

const API = 'http://localhost:8085';
const GTID = '9d2e5f1a-0000-4000-8000-000000000001';
const DETAIL: SessionDetail = {
  session: {
    id: 5, status: 'ACTIVE', zoneId: 1, zoneCode: 'Z1', zoneName: 'Zona 1 (crvena)', vehicleId: 7,
    registration: 'BG 123-AB', startAt: '2026-12-02T10:00:00Z', endAt: '2026-12-02T11:00:00Z', extensionCount: 0,
    canExtend: false, amountPaid: 120, currency: 'RSD', remainingSeconds: 3600,
  },
  payments: [{
    merchantOrderId: 'ORD-2026-AAAA', type: 'NEW', status: 'PAID', durationMinutes: 60, amount: 120, currency: 'RSD',
    paymentMethod: 'CARD', pspTransactionId: 'tx', globalTransactionId: GTID,
    acquirerTimestamp: '2026-12-02T10:00:00Z', createdAt: '2026-12-02T09:59:00Z',
  }],
  history: [{ fromStatus: null, toStatus: 'ACTIVE', endAt: '2026-12-02T11:00:00Z',
    reason: 'Plaćanje potvrđeno (ORD-2026-AAAA)', occurredAt: '2026-12-02T10:00:00Z' }],
};

describe('SessionDetailPage', () => {
  let fixture: ComponentFixture<SessionDetailPage>;
  let http: HttpTestingController;
  const q = (testId: string) =>
    (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>(`[data-testid="${testId}"]`);

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [SessionDetailPage],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(),
        { provide: LOCALE_ID, useValue: 'sr-Latn' }],
    });
    TestBed.inject(AppConfig).apply({ parkingApiUrl: API });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(SessionDetailPage);
    fixture.componentRef.setInput('id', '5');
    fixture.detectChanges();
    http.expectOne(`${API}/api/sessions/5`).flush(DETAIL);
    fixture.detectChanges();
  });

  afterEach(() => http.verify());

  it('prikazuje uplatu sa identifikatorima transakcije i trag promena', () => {
    expect(q('gtid')!.textContent).toContain(GTID);
    expect(q('payment')!.textContent).toContain('ORD-2026-AAAA');
    expect(q('history')!.textContent).toContain('Plaćanje potvrđeno');
  });

  it('dugme Produži samo kad canExtend', () => {
    expect(q('extend')).toBeNull();
  });

  it('proverava plaćanje kod PSP-a i prikazuje da li ga PSP potvrđuje', () => {
    q('check')!.click();
    http.expectOne(`${API}/api/sessions/5/payment-check`).flush({
      merchantOrderId: 'ORD-2026-AAAA', globalTransactionId: GTID, pspStatus: 'SUCCESS', pspAmount: 120,
      pspCurrency: 'RSD', confirmed: true, checkedAt: '2026-12-02T10:05:00Z',
    });
    fixture.detectChanges();

    expect(q('check-result')!.textContent).toContain('PSP potvrđuje uplatu');
  });
});

describe('SessionDetailPage produženje', () => {
  let fixture: ComponentFixture<SessionDetailPage>;
  let http: HttpTestingController;
  const q = (testId: string) =>
    (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>(`[data-testid="${testId}"]`);

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [SessionDetailPage],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(),
        { provide: LOCALE_ID, useValue: 'sr-Latn' }],
    });
    TestBed.inject(AppConfig).apply({ parkingApiUrl: API });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('prikazuje Produži kad canExtend', () => {
    fixture = TestBed.createComponent(SessionDetailPage);
    fixture.componentRef.setInput('id', '5');
    fixture.detectChanges();
    http.expectOne(`${API}/api/sessions/5`).flush({
      ...DETAIL,
      session: { ...DETAIL.session, canExtend: true },
    });
    fixture.detectChanges();

    expect(q('extend')!.textContent).toContain('Produži');
  });

  it('GRACE na detalju prikazuje Produženje u obradi', () => {
    fixture = TestBed.createComponent(SessionDetailPage);
    fixture.componentRef.setInput('id', '5');
    fixture.detectChanges();
    http.expectOne(`${API}/api/sessions/5`).flush({
      ...DETAIL,
      session: { ...DETAIL.session, status: 'GRACE', canExtend: false, remainingSeconds: 0 },
    });
    fixture.detectChanges();

    expect(q('status')!.textContent).toContain('Produženje u obradi');
    expect(q('extend')).toBeNull();
  });
});
