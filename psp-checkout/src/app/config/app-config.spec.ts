import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { AppConfig, normalizeApiUrl } from './app-config';

describe('normalizeApiUrl', () => {
  it('prihvata http(s) i skida završnu kosu crtu', () => {
    expect(normalizeApiUrl('http://localhost:8080')).toBe('http://localhost:8080');
    expect(normalizeApiUrl('http://localhost:8080/')).toBe('http://localhost:8080');
    expect(normalizeApiUrl(' http://psp.example/api// ')).toBe('http://psp.example/api');
  });

  it('odbija druge šeme, relativne adrese, kredencijale, query i fragment', () => {
    for (const value of [
      'javascript:alert(1)',
      'data:text/plain,x',
      'ftp://localhost',
      '/checkout',
      'localhost:8080',
      'http://user:pass@localhost:8080',
      'http://localhost:8080?x=1',
      'http://localhost:8080#x',
      '',
      '   ',
      42,
      null,
      undefined,
      {},
    ]) {
      expect(normalizeApiUrl(value)).withContext(String(value)).toBeNull();
    }
  });
});

describe('AppConfig', () => {
  let config: AppConfig;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    config = TestBed.inject(AppConfig);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('pre učitavanja nema adresu', () => {
    expect(config.pspApiUrl).toBeNull();
  });

  it('učitava adresu iz config.json (relativno, uz base href)', async () => {
    const done = config.load();
    http.expectOne({ method: 'GET', url: 'config.json' }).flush({ pspApiUrl: 'http://psp:8080/' });
    await done;

    expect(config.pspApiUrl).toBe('http://psp:8080');
  });

  it('neispravan config.json: adresa ostaje null, load ne baca', async () => {
    const done = config.load();
    http.expectOne('config.json').flush({ pspApiUrl: 'javascript:alert(1)' });
    await expectAsync(done).toBeResolved();
    expect(config.pspApiUrl).toBeNull();
  });

  it('config.json ne postoji: adresa ostaje null, load ne baca', async () => {
    config.apply({ pspApiUrl: 'http://localhost:8080' });
    const done = config.load();
    http.expectOne('config.json').flush('Not Found', { status: 404, statusText: 'Not Found' });
    await expectAsync(done).toBeResolved();
    expect(config.pspApiUrl).toBeNull();
  });

  it('telo koje nije objekat nije ispravno', () => {
    expect(config.apply('http://localhost:8080')).toBeFalse();
    expect(config.apply(null)).toBeFalse();
    expect(config.apply({ drugo: 'http://localhost:8080' })).toBeFalse();
    expect(config.apply({ pspApiUrl: 'http://localhost:8080' })).toBeTrue();
  });
});
