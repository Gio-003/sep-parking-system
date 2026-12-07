import { safeRedirectUrl } from './redirector';

describe('safeRedirectUrl', () => {
  it('propušta http i https', () => {
    expect(safeRedirectUrl('https://localhost:4201/pay/abc')).toBe('https://localhost:4201/pay/abc');
    expect(safeRedirectUrl('http://example.com/x?y=1')).toBe('http://example.com/x?y=1');
  });

  it('odbija druge šeme, relativne i prazne adrese', () => {
    for (const url of [
      'javascript:alert(1)',
      'JAVASCRIPT:alert(1)',
      'data:text/html,<script>alert(1)</script>',
      'ftp://example.com/',
      '//example.com/x',
      '/pay/abc',
      'nije url',
      '',
      null,
      undefined,
    ]) {
      expect(safeRedirectUrl(url)).withContext(String(url)).toBeNull();
    }
  });
});
