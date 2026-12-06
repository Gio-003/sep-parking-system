import { registerLocaleData } from '@angular/common';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import localeSrLatn from '@angular/common/locales/sr-Latn';
import { LOCALE_ID } from '@angular/core';
import { ComponentFixture, fakeAsync, TestBed, tick } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap } from '@angular/router';
import { CardPaymentResponse, PaymentForm } from './payment-api.service';
import { PaymentPage } from './payment-page';
import { Redirector } from './redirector';
import { AppConfig } from '../config/app-config';

registerLocaleData(localeSrLatn);

const PAYMENT_ID = '6c834344-ae26-4a0a-9379-472f50672cf8';
const PAY_URL = `https://localhost:8082/bank/pay/${PAYMENT_ID}`;
const RETURN_URL = `http://localhost:8083/card/return?paymentId=${PAYMENT_ID}`;
const PAN = '4111111111111111';
const CVV = '123';

/** Datum isteka kartice koji je uvek u budućnosti. */
const FUTURE_EXPIRY = `12/${String((new Date().getFullYear() + 2) % 100).padStart(2, '0')}`;

describe('PaymentPage', () => {
  let fixture: ComponentFixture<PaymentPage>;
  let http: HttpTestingController;
  let redirector: jasmine.SpyObj<Redirector>;

  const el = () => fixture.nativeElement as HTMLElement;
  const q = (testId: string) => el().querySelector(`[data-testid="${testId}"]`);
  const text = (testId: string) => q(testId)?.textContent?.trim() ?? '';

  function formResponse(expiresInMs = 15 * 60 * 1000): PaymentForm {
    return {
      paymentId: PAYMENT_ID,
      amount: 1464.38,
      currency: 'RSD',
      merchantName: 'Parking servis d.o.o.',
      expiresAt: new Date(Date.now() + expiresInMs).toISOString(),
    };
  }

  function create(): void {
    fixture = TestBed.createComponent(PaymentPage);
    fixture.detectChanges();
  }

  function loadForm(expiresInMs?: number): void {
    create();
    http.expectOne({ method: 'GET', url: PAY_URL }).flush(formResponse(expiresInMs));
    fixture.detectChanges();
  }

  function failLoad(status: number, body: object | null): void {
    create();
    const req = http.expectOne({ method: 'GET', url: PAY_URL });
    if (status === 0) {
      req.error(new ProgressEvent('error'));
    } else {
      req.flush(body, { status, statusText: 'Greška' });
    }
    fixture.detectChanges();
  }

  function type(id: string, value: string): void {
    const input = el().querySelector(`#${id}`) as HTMLInputElement;
    input.value = value;
    input.dispatchEvent(new Event('input'));
    input.dispatchEvent(new Event('blur'));
    fixture.detectChanges();
  }

  function fillValidCard(): void {
    type('pan', PAN);
    type('expiry', FUTURE_EXPIRY);
    type('securityCode', CVV);
    type('cardHolderName', 'Petar Petrović');
  }

  function clickPay(): void {
    (q('pay-button') as HTMLButtonElement).click();
    fixture.detectChanges();
  }

  function respond(response: Partial<CardPaymentResponse>): void {
    http.expectOne({ method: 'POST', url: PAY_URL }).flush({
      paymentId: PAYMENT_ID,
      status: 'RESERVED',
      message: 'Plaćanje je uspešno',
      redirectUrl: `${RETURN_URL}&status=RESERVED`,
      ...response,
    });
    fixture.detectChanges();
  }

  beforeEach(() => {
    redirector = jasmine.createSpyObj<Redirector>('Redirector', ['go']);
    TestBed.configureTestingModule({
      imports: [PaymentPage],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: LOCALE_ID, useValue: 'sr-Latn' },
        { provide: Redirector, useValue: redirector },
        {
          provide: ActivatedRoute,
          useValue: { snapshot: { paramMap: convertToParamMap({ paymentId: PAYMENT_ID }) } },
        },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    TestBed.inject(AppConfig).apply({ bankApiUrl: 'https://localhost:8082' });
  });

  afterEach(() => {
    fixture?.destroy();
    http.verify();
  });

  // --- učitavanje ---

  it('prikazuje učitavanje dok banka ne odgovori', () => {
    create();
    expect(q('loading')).not.toBeNull();
    http.expectOne(PAY_URL).flush(formResponse());
  });

  it('prikazuje iznos i prodavca kao tekst, bez polja za iznos', () => {
    loadForm();

    expect(text('amount')).toBe('1.464,38 RSD');
    expect(text('merchant')).toBe('Parking servis d.o.o.');
    const inputIds = Array.from(el().querySelectorAll('input')).map((i) => i.id);
    expect(inputIds).toEqual(['pan', 'expiry', 'securityCode', 'cardHolderName']);
  });

  it('polja kartice imaju autocomplete cc-*', () => {
    loadForm();
    const ac = (id: string) => el().querySelector(`#${id}`)?.getAttribute('autocomplete');

    expect(ac('pan')).toBe('cc-number');
    expect(ac('expiry')).toBe('cc-exp');
    expect(ac('securityCode')).toBe('cc-csc');
    expect(ac('cardHolderName')).toBe('cc-name');
    expect(el().querySelector('#securityCode')?.getAttribute('type')).toBe('password');
    expect(el().querySelector('form')?.hasAttribute('action')).toBeFalse();
  });

  // --- 404 / 410: poruka banke, bez forme ---

  it('404: prikazuje poruku banke bez forme', () => {
    failLoad(404, { status: 404, message: 'Plaćanje nije pronađeno', fieldErrors: [], redirectUrl: null });

    expect(text('unavailable-message')).toBe('Plaćanje nije pronađeno');
    expect(q('card-form')).toBeNull();
    expect(q('return-link')).toBeNull();
  });

  it('410 (isteklo): prikazuje poruku banke i link za povratak, bez forme', () => {
    failLoad(410, {
      status: 410,
      message: 'Rok za plaćanje je istekao',
      fieldErrors: [],
      redirectUrl: `${RETURN_URL}&status=EXPIRED`,
    });

    expect(text('unavailable-message')).toBe('Rok za plaćanje je istekao');
    expect(q('card-form')).toBeNull();
    expect(q('return-link')?.getAttribute('href')).toBe(`${RETURN_URL}&status=EXPIRED`);
    expect(redirector.go).not.toHaveBeenCalled();
  });

  it('410 (iskorišćeno): prikazuje poruku banke bez forme', () => {
    failLoad(410, {
      status: 410,
      message: 'Plaćanje je već pokušano',
      fieldErrors: [],
      redirectUrl: `${RETURN_URL}&status=DECLINED`,
    });

    expect(text('unavailable-message')).toBe('Plaćanje je već pokušano');
    expect(q('card-form')).toBeNull();
  });

  it('410 sa nebezbednim redirectUrl ne prikazuje link', () => {
    failLoad(410, { status: 410, message: 'Plaćanje je već pokušano', redirectUrl: 'javascript:alert(1)' });

    expect(q('return-link')).toBeNull();
  });

  it('neispravan paymentId (400) i nedostupna banka imaju opštu poruku', () => {
    failLoad(400, { status: 400, message: 'Neispravan ili nedostaje parametar: paymentId' });
    expect(text('unavailable-message')).toBe('Neispravan link za plaćanje');
    fixture.destroy();

    failLoad(0, null);
    expect(text('unavailable-message')).toBe('Banka trenutno nije dostupna');
    expect(q('card-form')).toBeNull();
  });

  it('bez config.json prikazuje da banka nije dostupna i ne šalje zahtev', () => {
    TestBed.inject(AppConfig).apply({});
    create();
    fixture.detectChanges();

    http.expectNone(() => true);
    expect(text('unavailable-message')).toBe('Banka trenutno nije dostupna');
    expect(q('card-form')).toBeNull();
  });

  // --- validacija i logo-i ---

  it('ističe prepoznatu karticu po BIN-u dok se kuca', () => {
    loadForm();
    const logo = (brand: string) => el().querySelector(`img[data-brand="${brand}"]`)!;

    type('pan', '4');
    expect(logo('VISA').classList).toContain('active');
    expect(logo('MASTERCARD').classList).toContain('dimmed');
    expect(logo('DINACARD').classList).toContain('dimmed');

    type('pan', '9891');
    expect(logo('DINACARD').classList).toContain('active');
    expect(logo('VISA').classList).toContain('dimmed');

    type('pan', '');
    expect(el().querySelectorAll('img.active, img.dimmed').length).toBe(0);
  });

  it('formatira PAN u grupe po 4 cifre', () => {
    loadForm();
    type('pan', '4111111111111111');
    expect((el().querySelector('#pan') as HTMLInputElement).value).toBe('4111 1111 1111 1111');
  });

  it('PAN sa nepodržanim BIN-om je greška "Kartica nije podržana"', () => {
    loadForm();
    type('pan', '6011111111111117'); // Discover, Luhn prolazi
    expect(text('error-pan')).toBe('Kartica nije podržana');
  });

  it('neispravna forma se ne šalje i prikazuje greške', () => {
    loadForm();
    type('pan', '4111111111111112');
    type('expiry', '13/29');
    type('securityCode', '12');
    type('cardHolderName', 'P');
    clickPay();

    expect(text('error-pan')).toBe('Broj kartice nije ispravan');
    expect(text('error-expiry')).toBe('Datum isteka mora biti u formatu MM/YY');
    expect(text('error-securityCode')).toBe('Sigurnosni kod mora imati 3 cifre');
    expect(text('error-cardHolderName')).toContain('2–50 karaktera');
    http.expectNone({ method: 'POST' });
  });

  it('istekla kartica se ne šalje', () => {
    loadForm();
    fillValidCard();
    type('expiry', '01/20');
    clickPay();

    expect(text('error-expiry')).toBe('Kartica je istekla');
    http.expectNone({ method: 'POST' });
  });

  // --- slanje ---

  it('šalje samo podatke kartice (bez iznosa) i zaključava dugme posle prvog klika', () => {
    loadForm();
    fillValidCard();

    clickPay();
    clickPay(); // dupli klik

    const req = http.expectOne({ method: 'POST', url: PAY_URL });
    expect(req.request.body).toEqual({
      pan: PAN,
      securityCode: CVV,
      cardHolderName: 'Petar Petrović',
      expiry: FUTURE_EXPIRY,
    });
    expect((q('pay-button') as HTMLButtonElement).disabled).toBeTrue();
    expect(text('pay-button')).toBe('Obrada plaćanja…');
    req.flush({ paymentId: PAYMENT_ID, status: 'RESERVED', message: 'Plaćanje je uspešno', redirectUrl: RETURN_URL });
  });

  it('posle uspeha prikazuje poruku 3 s sa odbrojavanjem, pa preusmerava', fakeAsync(() => {
    loadForm();
    fillValidCard();
    clickPay();
    respond({ status: 'RESERVED' });

    expect(text('result-message')).toBe('Plaćanje je uspešno');
    expect(text('countdown')).toContain('3 s');
    expect(q('continue-link')?.getAttribute('href')).toBe(`${RETURN_URL}&status=RESERVED`);

    tick(1000);
    fixture.detectChanges();
    expect(text('countdown')).toContain('2 s');
    expect(q('continue-link')).not.toBeNull();
    expect(redirector.go).not.toHaveBeenCalled();

    tick(2000);
    expect(redirector.go).toHaveBeenCalledOnceWith(`${RETURN_URL}&status=RESERVED`);

    tick(5000);
    expect(redirector.go).toHaveBeenCalledTimes(1);
  }));

  it('"Nastavi odmah" preusmerava odmah i gasi odbrojavanje', fakeAsync(() => {
    loadForm();
    fillValidCard();
    clickPay();
    respond({ status: 'DECLINED', message: 'Plaćanje je odbijeno.', redirectUrl: `${RETURN_URL}&status=DECLINED` });

    expect(text('result-message')).toBe('Plaćanje je odbijeno.');
    (q('continue-link') as HTMLAnchorElement).click();
    expect(redirector.go).toHaveBeenCalledOnceWith(`${RETURN_URL}&status=DECLINED`);

    tick(5000);
    expect(redirector.go).toHaveBeenCalledTimes(1);
  }));

  it('ne preusmerava na nebezbedan redirectUrl', fakeAsync(() => {
    loadForm();
    fillValidCard();
    clickPay();
    respond({ redirectUrl: 'javascript:alert(1)' });

    expect(q('continue-link')).toBeNull();
    tick(5000);
    expect(redirector.go).not.toHaveBeenCalled();
  }));

  it('400 od banke: prikazuje grešku polja i otključava dugme (pokušaj nije potrošen)', () => {
    loadForm();
    fillValidCard();
    clickPay();
    http.expectOne({ method: 'POST', url: PAY_URL }).flush(
      {
        status: 400,
        message: 'Neispravni podaci',
        fieldErrors: [{ field: 'cardHolderName', message: 'Ime vlasnika nije ispravno' }],
        redirectUrl: null,
      },
      { status: 400, statusText: 'Bad Request' },
    );
    fixture.detectChanges();

    expect(text('server-error')).toBe('Neispravni podaci');
    expect(text('error-cardHolderName')).toBe('Ime vlasnika nije ispravno');
    expect((q('pay-button') as HTMLButtonElement).disabled).toBeFalse();

    type('cardHolderName', 'Petar Petrovic');
    clickPay();
    http.expectOne({ method: 'POST', url: PAY_URL }).flush({
      paymentId: PAYMENT_ID,
      status: 'RESERVED',
      message: 'Plaćanje je uspešno',
      redirectUrl: RETURN_URL,
    });
  });

  it('410 na slanje (drugi tab) prikazuje poruku banke bez forme', () => {
    loadForm();
    fillValidCard();
    clickPay();
    http.expectOne({ method: 'POST', url: PAY_URL }).flush(
      { status: 410, message: 'Plaćanje je već pokušano', redirectUrl: `${RETURN_URL}&status=RESERVED` },
      { status: 410, statusText: 'Gone' },
    );
    fixture.detectChanges();

    expect(text('unavailable-message')).toBe('Plaćanje je već pokušano');
    expect(q('card-form')).toBeNull();
  });

  it('greška servera na slanje: ishod nije potvrđen, ponovni pokušaj nije ponuđen', () => {
    loadForm();
    fillValidCard();
    clickPay();
    http.expectOne({ method: 'POST', url: PAY_URL }).flush(null, { status: 500, statusText: 'Error' });
    fixture.detectChanges();

    expect(text('unavailable-message')).toBe('Ishod plaćanja nije potvrđen');
    expect(q('pay-button')).toBeNull();
  });

  // --- rok forme ---

  it('prikazuje preostalo vreme i po isteku prelazi na "Rok za plaćanje je istekao" bez zahteva', fakeAsync(() => {
    loadForm(3000);
    expect(text('remaining')).toContain('00:03');

    fillValidCard();
    tick(1000);
    fixture.detectChanges();
    expect(text('remaining')).toContain('00:02');

    tick(2000);
    fixture.detectChanges();
    expect(text('unavailable-message')).toBe('Rok za plaćanje je istekao');
    expect(q('card-form')).toBeNull();
    http.expectNone({ method: 'POST' });
    // podaci kartice su obrisani iz forme
    const form = (fixture.componentInstance as unknown as { form: { getRawValue(): Record<string, string> } }).form;
    expect(form.getRawValue()['pan']).toBe('');
    expect(form.getRawValue()['securityCode']).toBe('');
  }));

  it('forma koja je već istekla pri učitavanju odmah prikazuje poruku', fakeAsync(() => {
    loadForm(-1000);
    expect(text('unavailable-message')).toBe('Rok za plaćanje je istekao');
    expect(q('card-form')).toBeNull();
  }));

  it('preostalo vreme je u formatu mm:ss', fakeAsync(() => {
    loadForm(15 * 60 * 1000);
    expect(text('remaining')).toContain('15:00');
    tick(61_000);
    fixture.detectChanges();
    expect(text('remaining')).toContain('13:59');
    fixture.destroy(); // gasi tajmer roka unutar fakeAsync zone
  }));

  // --- PCI ---

  it('PAN i CVV ne idu u storage, console ni URL, i brišu se posle odgovora', fakeAsync(() => {
    const storageSpy = spyOn(Storage.prototype, 'setItem').and.callThrough();
    const consoleSpies = (['log', 'info', 'warn', 'error', 'debug'] as const).map((m) =>
      spyOn(console, m).and.callThrough(),
    );

    loadForm();
    fillValidCard();
    clickPay();
    const req = http.expectOne({ method: 'POST', url: PAY_URL });
    expect(req.request.urlWithParams).toBe(PAY_URL);
    req.flush({ paymentId: PAYMENT_ID, status: 'RESERVED', message: 'Plaćanje je uspešno', redirectUrl: RETURN_URL });
    fixture.detectChanges();
    tick(3000);

    expect(storageSpy).not.toHaveBeenCalled();
    consoleSpies.forEach((spy) => expect(spy).not.toHaveBeenCalled());
    const form = (fixture.componentInstance as unknown as { form: { getRawValue(): Record<string, string> } }).form;
    expect(form.getRawValue()['pan']).toBe('');
    expect(form.getRawValue()['securityCode']).toBe('');
  }));
});
