import { registerLocaleData } from '@angular/common';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import localeSrLatn from '@angular/common/locales/sr-Latn';
import { LOCALE_ID } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { AppConfig } from '../config/app-config';
import { ExtensionQuote } from '../core/api.models';
import { Redirector } from '../core/redirector';
import { ExtendSessionPage } from './extend-session-page';

registerLocaleData(localeSrLatn);

const API = 'http://localhost:8085';
const QUOTE: ExtensionQuote = {
  sessionId: 5, baseEndAt: '2026-12-02T11:00:00Z', currency: 'RSD', calculatedAt: '2026-12-02T10:00:00Z',
  maxDurationMinutes: 60, unavailableReason: null,
  options: [
    { durationMinutes: 30, amount: 45, newEndAt: '2026-12-02T11:30:00Z' },
    { durationMinutes: 60, amount: 90, newEndAt: '2026-12-02T12:00:00Z' },
  ],
};
const PSP_URL = 'http://localhost:4202/checkout/3f1c2b9e-6a0d-4c1e-9a43-5b2f0c7d8e11';

describe('ExtendSessionPage', () => {
  let fixture: ComponentFixture<ExtendSessionPage>;
  let http: HttpTestingController;
  let redirector: jasmine.SpyObj<Redirector>;

  const el = () => fixture.nativeElement as HTMLElement;
  const q = (testId: string) => el().querySelector<HTMLElement>(`[data-testid="${testId}"]`);
  const option = (minutes: number) =>
    el().querySelector<HTMLButtonElement>(`button[data-duration="${minutes}"]`)!;

  beforeEach(() => {
    redirector = jasmine.createSpyObj<Redirector>('Redirector', ['go']);
    TestBed.configureTestingModule({
      imports: [ExtendSessionPage],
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

  function open(quote: ExtensionQuote = QUOTE): void {
    fixture = TestBed.createComponent(ExtendSessionPage);
    fixture.componentRef.setInput('id', '5');
    fixture.detectChanges();
    http.expectOne(`${API}/api/sessions/5/extension-quote`).flush(quote);
    fixture.detectChanges();
  }

  it('prikazuje trajanja i cene iz extension-quote', () => {
    open();

    expect(q('quote')).not.toBeNull();
    expect(option(30).textContent).toContain('45,00 RSD');
    expect(option(60).textContent).toContain('90,00 RSD');
    expect((q('pay') as HTMLButtonElement).disabled).toBeTrue();

    option(30).click();
    fixture.detectChanges();
    expect(q('amount')!.textContent).toContain('45,00 RSD');
  });

  it('šalje expectedAmount i preusmerava na paymentPageUrl', () => {
    open();
    option(30).click();
    fixture.detectChanges();
    (q('pay') as HTMLButtonElement).click();

    const req = http.expectOne(`${API}/api/sessions/5/extensions`);
    expect(req.request.body).toEqual({ durationMinutes: 30, expectedAmount: 45 });
    req.flush({ paymentPageUrl: PSP_URL, merchantOrderId: 'ORD-EXT' });
    fixture.detectChanges();

    expect(redirector.go).toHaveBeenCalledOnceWith(PSP_URL);
  });

  it('409 Cena se promenila: osvežava quote i pokazuje novu cenu', () => {
    open();
    option(30).click();
    fixture.detectChanges();
    (q('pay') as HTMLButtonElement).click();
    http.expectOne(`${API}/api/sessions/5/extensions`).flush(
      { status: 409, message: 'Cena se promenila' },
      { status: 409, statusText: 'Conflict' },
    );
    http.expectOne(`${API}/api/sessions/5/extension-quote`).flush({
      ...QUOTE,
      options: [{ durationMinutes: 30, amount: 60, newEndAt: '2026-12-02T11:30:00Z' }],
    });
    fixture.detectChanges();

    expect(q('notice')!.textContent).toContain('Cena se promenila');
    expect(option(30).textContent).toContain('60,00 RSD');
    expect(q('amount')!.textContent).toContain('60,00 RSD');
    expect(redirector.go).not.toHaveBeenCalled();
  });

  it('409 produženje u toku: Nastavi plaćanje na postojeći paymentPageUrl', () => {
    open();
    option(30).click();
    fixture.detectChanges();
    (q('pay') as HTMLButtonElement).click();
    http.expectOne(`${API}/api/sessions/5/extensions`).flush(
      { status: 409, message: 'Produženje je već u toku', paymentPageUrl: PSP_URL },
      { status: 409, statusText: 'Conflict' },
    );
    fixture.detectChanges();

    const link = q('continue-pay') as HTMLAnchorElement;
    expect(link).not.toBeNull();
    expect(link.textContent).toContain('Nastavi plaćanje');
    expect(link.getAttribute('href')).toBe(PSP_URL);
    link.click();
    expect(redirector.go).toHaveBeenCalledOnceWith(PSP_URL);
  });
});
