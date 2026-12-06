import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { AppConfig, normalizeApiUrl } from './app-config';

describe('normalizeApiUrl', () => {
  it('prihvata http(s) i skida završnu kosu crtu', () => {
    expect(normalizeApiUrl('https://localhost:8082')).toBe('https://localhost:8082');
    expect(normalizeApiUrl('https://localhost:8082/')).toBe('https://localhost:8082');
    expect(normalizeApiUrl(' http://banka.example/api// ')).toBe('http://banka.example/api');
  });

  it('odbija druge šeme, relativne adrese, kredencijale, query i fragment', () => {
    for (const value of [
      'javascript:alert(1)',
      'data:text/plain,x',
      'ftp://localhost',
      '/bank',
      'localhost:8082',
      'https://user:pass@localhost:8082',
      'https://localhost:8082?x=1',
      'https://localhost:8082#x',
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
    expect(config.bankApiUrl).toBeNull();
  });

  it('učitava adresu iz config.json (relativno, uz base href)', async () => {
    const done = config.load();
    http.expectOne({ method: 'GET', url: 'config.json' }).flush({ bankApiUrl: 'https://banka:8082/' });
    await done;

    expect(config.bankApiUrl).toBe('https://banka:8082');
  });

  it('neispravan config.json: adresa ostaje null, load ne baca', async () => {
    const done = config.load();
    http.expectOne('config.json').flush({ bankApiUrl: 'javascript:alert(1)' });
    await expectAsync(done).toBeResolved();
    expect(config.bankApiUrl).toBeNull();
  });

  it('config.json ne postoji: adresa ostaje null, load ne baca', async () => {
    config.apply({ bankApiUrl: 'https://localhost:8082' });
    const done = config.load();
    http.expectOne('config.json').flush('Not Found', { status: 404, statusText: 'Not Found' });
    await expectAsync(done).toBeResolved();
    expect(config.bankApiUrl).toBeNull();
  });

  it('telo koje nije objekat nije ispravno', () => {
    expect(config.apply('https://localhost:8082')).toBeFalse();
    expect(config.apply(null)).toBeFalse();
    expect(config.apply({ drugo: 'https://localhost:8082' })).toBeFalse();
    expect(config.apply({ bankApiUrl: 'https://localhost:8082' })).toBeTrue();
  });
});
