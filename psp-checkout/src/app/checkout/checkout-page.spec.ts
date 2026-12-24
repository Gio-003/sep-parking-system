import { registerLocaleData } from '@angular/common';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import localeSrLatn from '@angular/common/locales/sr-Latn';
import { LOCALE_ID } from '@angular/core';
import { ComponentFixture, discardPeriodicTasks, fakeAsync, TestBed, tick } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap } from '@angular/router';
import { CheckoutView } from './checkout-api.service';
import { CheckoutPage, MSG_EXPIRED, MSG_METHOD_FAILED, MSG_UNAVAILABLE } from './checkout-page';
import { Redirector } from './redirector';
import { AppConfig } from '../config/app-config';

registerLocaleData(localeSrLatn);

const ID = '3f1c2b8e-55a4-4f6e-9d0a-2c7b9e1f4a10';
const VIEW_URL = `http://localhost:8080/checkout/api/${ID}`;
const CARD_URL = `${VIEW_URL}/methods/CARD`;
const QR_URL = `${VIEW_URL}/methods/QR`;
const RETURN_URL = `http://localhost:8080/checkout/${ID}/return`;
const FORM_URL = 'https://localhost:4201/pay/6c834344-ae26-4a0a-9379-472f50672cf8';

describe('CheckoutPage', () => {
  let fixture: ComponentFixture<CheckoutPage>;
  let http: HttpTestingController;
  let redirector: jasmine.SpyObj<Redirector>;

  const el = () => fixture.nativeElement as HTMLElement;
  const q = (testId: string) => el().querySelector(`[data-testid="${testId}"]`);
  const text = (testId: string) => q(testId)?.textContent?.trim() ?? '';
  const buttons = () => Array.from(el().querySelectorAll<HTMLButtonElement>('button[data-method]'));
  const button = (code: string) =>
    el().querySelector<HTMLButtonElement>(`button[data-method="${code}"]`)!;
  const href = (testId: string) => q(testId)?.getAttribute('href');

  function view(overrides: Partial<CheckoutView> = {}, expiresInMs = 15 * 60 * 1000): CheckoutView {
    return {
      pspTransactionId: ID,
      merchantName: 'Parking servis d.o.o.',
      amount: 1464.38,
      currency: 'RSD',
      status: 'INITIATED',
      expiresAt: new Date(Date.now() + expiresInMs).toISOString(),
      paymentMethod: null,
      paymentUrl: null,
      methods: [
        { code: 'CARD', name: 'Platna kartica' },
        { code: 'QR', name: 'IPS QR kod' },
      ],
      ...overrides,
    };
  }

  function create(): void {
    fixture = TestBed.createComponent(CheckoutPage);
    fixture.detectChanges();
  }

  function load(overrides: Partial<CheckoutView> = {}, expiresInMs?: number): void {
    create();
    http.expectOne({ method: 'GET', url: VIEW_URL }).flush(view(overrides, expiresInMs));
    fixture.detectChanges();
  }

  function failLoad(status: number, body: object | null = null): void {
    create();
    const req = http.expectOne({ method: 'GET', url: VIEW_URL });
    if (status === 0) {
      req.error(new ProgressEvent('error'));
    } else {
      req.flush(body, { status, statusText: 'Greška' });
    }
    fixture.detectChanges();
  }

  function click(code: string): void {
    button(code).click();
    fixture.detectChanges();
  }

  function fail(url: string, status: number, message?: string): void {
    const req = http.expectOne({ method: 'POST', url });
    if (status === 0) {
      req.error(new ProgressEvent('error'));
    } else {
      req.flush(message ? { status, error: 'Greška', message } : null, {
        status,
        statusText: 'Greška',
      });
    }
    fixture.detectChanges();
  }

  beforeEach(() => {
    redirector = jasmine.createSpyObj<Redirector>('Redirector', ['go']);
    TestBed.configureTestingModule({
      imports: [CheckoutPage],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: LOCALE_ID, useValue: 'sr-Latn' },
        { provide: Redirector, useValue: redirector },
        {
          provide: ActivatedRoute,
          useValue: { snapshot: { paramMap: convertToParamMap({ pspTransactionId: ID }) } },
        },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    TestBed.inject(AppConfig).apply({ pspApiUrl: 'http://localhost:8080' });
  });

  afterEach(() => {
    fixture?.destroy();
    http.verify();
  });

  // --- prikaz ---

  it('prikazuje učitavanje dok PSP ne odgovori', () => {
    create();
    expect(q('loading')).not.toBeNull();
    http.expectOne(VIEW_URL).flush(view());
  });

  it('prikazuje iznos i prodavca kao tekst i dugme za svaku ponuđenu metodu', () => {
    load();

    expect(text('amount')).toBe('1.464,38 RSD');
    expect(text('merchant')).toBe('Parking servis d.o.o.');
    expect(el().querySelectorAll('input, select, textarea').length).toBe(0);
    expect(buttons().map((b) => b.textContent?.trim())).toEqual(['Platna kartica', 'IPS QR kod']);
    expect(buttons().every((b) => !b.disabled)).toBeTrue();
    expect(href('cancel-link')).toBe(RETURN_URL);
  });

  it('iznos uvek ima dve decimale', () => {
    load({ amount: 300, currency: 'EUR' });
    expect(text('amount')).toBe('300,00 EUR');
  });

  it('bez ponuđenih metoda prikazuje poruku i povratak na prodavca', () => {
    load({ methods: [] });

    expect(buttons().length).toBe(0);
    expect(text('closed-message')).toBe('Nijedan način plaćanja trenutno nije dostupan');
    expect(href('return-link')).toBe(RETURN_URL);
  });

  // --- rok ---

  it('odbrojava do expiresAt i po isteku prikazuje poruku bez slanja zahteva', fakeAsync(() => {
    load({}, 65_000);
    expect(text('remaining')).toContain('01:05');

    tick(5_000);
    fixture.detectChanges();
    expect(text('remaining')).toContain('01:00');

    tick(60_000);
    fixture.detectChanges();
    expect(text('closed-message')).toBe(MSG_EXPIRED);
    expect(href('return-link')).toBe(RETURN_URL);
    expect(buttons().length).toBe(0);
    http.expectNone(() => true);
  }));

  it('već istekao rok pri učitavanju odmah prikazuje poruku', () => {
    load({}, -1_000);
    expect(text('closed-message')).toBe(MSG_EXPIRED);
    expect(buttons().length).toBe(0);
  });

  it('istek dok izbor čeka odgovor ne prekida izbor: ishod određuje PSP', fakeAsync(() => {
    load({}, 2_000);
    click('CARD');

    tick(3_000);
    fixture.detectChanges();
    expect(q('closed')).toBeNull();

    http.expectOne(CARD_URL).flush({ paymentMethod: 'CARD', paymentUrl: FORM_URL });
    fixture.detectChanges();
    expect(redirector.go).toHaveBeenCalledOnceWith(FORM_URL);
  }));

  // --- izbor ---

  it('posle izbora zaključava sva dugmad i šalje samo jedan zahtev', () => {
    load();
    click('CARD');

    expect(buttons().every((b) => b.disabled)).toBeTrue();
    expect(button('CARD').textContent?.trim()).toBe('Povezivanje…');
    button('CARD').click();
    button('QR').click();
    // i direktan poziv (npr. dupli događaj) ignoriše se dok izbor traje
    (fixture.componentInstance as unknown as { choose(code: string): void }).choose('QR');

    const req = http.expectOne({ method: 'POST', url: CARD_URL });
    expect(req.request.body).toBeNull();
    http.expectNone(QR_URL);
    req.flush({ paymentMethod: 'CARD', paymentUrl: FORM_URL });
  });

  it('preusmerava na paymentUrl i dugmad ostaju zaključana', () => {
    load();
    click('CARD');
    http.expectOne(CARD_URL).flush({ paymentMethod: 'CARD', paymentUrl: FORM_URL });
    fixture.detectChanges();

    expect(redirector.go).toHaveBeenCalledOnceWith(FORM_URL);
    expect(q('leaving')).not.toBeNull();
    expect(buttons().length).toBe(0);
    expect(href('continue-link')).toBe(FORM_URL);
  });

  it('link "Nastavi" ponovo preusmerava na istu adresu', () => {
    load();
    click('CARD');
    http.expectOne(CARD_URL).flush({ paymentMethod: 'CARD', paymentUrl: FORM_URL });
    fixture.detectChanges();

    (q('continue-link') as HTMLAnchorElement).click();
    expect(redirector.go).toHaveBeenCalledTimes(2);
    expect(redirector.go.calls.mostRecent().args).toEqual([FORM_URL]);
  });

  for (const unsafe of ['javascript:alert(1)', 'data:text/html,x', '/pay/abc', '']) {
    it(`ne preusmerava na paymentUrl koji nije http(s): "${unsafe}"`, () => {
      load();
      click('CARD');
      http.expectOne(CARD_URL).flush({ paymentMethod: 'CARD', paymentUrl: unsafe });
      fixture.detectChanges();

      expect(redirector.go).not.toHaveBeenCalled();
      expect(text('closed-message')).toBe(MSG_METHOD_FAILED);
      expect(href('return-link')).toBe(RETURN_URL);
      expect(el().innerHTML).not.toContain('javascript:');
    });
  }

  // --- greške izbora ---

  it('409: poruka PSP-a, bez ponovnog izbora', () => {
    load();
    click('QR');
    fail(QR_URL, 409, 'Način plaćanja je već izabran');

    expect(text('closed-message')).toBe('Način plaćanja je već izabran');
    expect(href('return-link')).toBe(RETURN_URL);
    expect(buttons().length).toBe(0);
    expect(redirector.go).not.toHaveBeenCalled();
  });

  it('409 kad je plaćanje završeno', () => {
    load();
    click('CARD');
    fail(CARD_URL, 409, 'Plaćanje je završeno');
    expect(text('closed-message')).toBe('Plaćanje je završeno');
  });

  it('410: rok je istekao', () => {
    load();
    click('CARD');
    fail(CARD_URL, 410, 'Rok za plaćanje je istekao');

    expect(text('closed-message')).toBe(MSG_EXPIRED);
    expect(href('return-link')).toBe(RETURN_URL);
    expect(buttons().length).toBe(0);
  });

  it('503: poruka i dugmad se otključavaju, ponovni izbor radi', () => {
    load();
    click('CARD');
    fail(CARD_URL, 503, MSG_UNAVAILABLE);

    expect(text('error')).toBe(MSG_UNAVAILABLE);
    expect(buttons().every((b) => !b.disabled)).toBeTrue();
    expect(button('CARD').textContent?.trim()).toBe('Platna kartica');

    click('CARD');
    expect(q('error')).toBeNull();
    http.expectOne(CARD_URL).flush({ paymentMethod: 'CARD', paymentUrl: FORM_URL });
    expect(redirector.go).toHaveBeenCalledOnceWith(FORM_URL);
  });

  it('greška mreže pri izboru: opšta poruka i može ponovo', () => {
    load();
    click('CARD');
    fail(CARD_URL, 0);

    expect(text('error')).toBe(MSG_UNAVAILABLE);
    expect(buttons().every((b) => !b.disabled)).toBeTrue();
  });

  it('500 bez tela: opšta poruka i može ponovo', () => {
    load();
    click('CARD');
    fail(CARD_URL, 500);
    expect(text('error')).toBe(MSG_UNAVAILABLE);
    expect(buttons().every((b) => !b.disabled)).toBeTrue();
  });

  it('503 posle isteka roka: poruka o isteku umesto ponovnog izbora', fakeAsync(() => {
    load({}, 2_000);
    click('CARD');
    tick(3_000);
    fail(CARD_URL, 503, MSG_UNAVAILABLE);

    expect(text('closed-message')).toBe(MSG_EXPIRED);
    expect(buttons().length).toBe(0);
    discardPeriodicTasks();
  }));

  it('502: servis je odbio plaćanje, bez ponovnog izbora', () => {
    load();
    click('CARD');
    fail(CARD_URL, 502, MSG_METHOD_FAILED);

    expect(text('closed-message')).toBe(MSG_METHOD_FAILED);
    expect(href('return-link')).toBe(RETURN_URL);
  });

  it('400: metoda nije dostupna, druga se može izabrati', () => {
    load();
    click('QR');
    fail(QR_URL, 400, 'Način plaćanja nije dostupan');

    expect(text('error')).toBe('Način plaćanja nije dostupan');
    click('CARD');
    http.expectOne(CARD_URL).flush({ paymentMethod: 'CARD', paymentUrl: FORM_URL });
    expect(redirector.go).toHaveBeenCalledOnceWith(FORM_URL);
  });

  // --- stanje sa servera ---

  it('REDIRECTED: nudi nastavak bez automatskog preusmerenja', () => {
    load({ status: 'REDIRECTED', paymentMethod: 'CARD', paymentUrl: FORM_URL, methods: [] });

    expect(q('in-progress')).not.toBeNull();
    expect(redirector.go).not.toHaveBeenCalled();
    expect(href('continue-link')).toBe(FORM_URL);
    expect(href('return-link')).toBe(RETURN_URL);

    (q('continue-link') as HTMLAnchorElement).click();
    expect(redirector.go).toHaveBeenCalledOnceWith(FORM_URL);
  });

  it('REDIRECTED sa paymentUrl koji nije http(s): bez linka za nastavak', () => {
    load({
      status: 'REDIRECTED',
      paymentMethod: 'CARD',
      paymentUrl: 'javascript:alert(1)',
      methods: [],
    });

    expect(q('continue-link')).toBeNull();
    expect(el().innerHTML).not.toContain('javascript:');
  });

  const finals: [CheckoutView['status'], string][] = [
    ['SUCCESS', 'Plaćanje je uspešno'],
    ['FAILED', 'Plaćanje nije uspelo'],
    ['ERROR', 'Došlo je do greške pri plaćanju'],
    ['EXPIRED', MSG_EXPIRED],
  ];
  for (const [status, message] of finals) {
    it(`${status}: poruka i povratak na prodavca preko PSP-a`, () => {
      load({ status, paymentMethod: 'CARD', methods: [] });

      expect(text('closed-message')).toBe(message);
      expect(href('return-link')).toBe(RETURN_URL);
      expect(buttons().length).toBe(0);
    });
  }

  // --- greške učitavanja ---

  it('404: plaćanje ne postoji, bez povratka (PSP ne zna prodavca)', () => {
    failLoad(404, { status: 404, error: 'Not Found', message: 'Plaćanje ne postoji' });
    expect(text('closed-message')).toBe('Plaćanje ne postoji');
    expect(q('return-link')).toBeNull();
  });

  it('400: neispravan link', () => {
    failLoad(400, { status: 400, error: 'Bad Request', message: 'x' });
    expect(text('closed-message')).toBe('Neispravan link za plaćanje');
  });

  it('greška mreže ili 5xx pri učitavanju: servis nije dostupan', () => {
    failLoad(0);
    expect(text('closed-message')).toBe('Servis za plaćanje trenutno nije dostupan');
  });

  it('bez config.json prikazuje da servis nije dostupan i ne šalje zahtev', () => {
    TestBed.inject(AppConfig).apply({ pspApiUrl: 'javascript:alert(1)' });
    create();
    fixture.detectChanges();

    http.expectNone(() => true);
    expect(text('closed-message')).toBe('Servis za plaćanje trenutno nije dostupan');
    expect(q('return-link')).toBeNull();
  });

  // --- bez skladištenja ---

  it('ništa ne upisuje u localStorage, sessionStorage ni kolačiće', () => {
    const setItem = spyOn(Storage.prototype, 'setItem').and.callThrough();
    const cookie = document.cookie;

    load();
    click('QR');
    fail(QR_URL, 503, MSG_UNAVAILABLE);
    click('CARD');
    http.expectOne(CARD_URL).flush({ paymentMethod: 'CARD', paymentUrl: FORM_URL });
    fixture.detectChanges();

    expect(setItem).not.toHaveBeenCalled();
    expect(document.cookie).toBe(cookie);
  });
});
