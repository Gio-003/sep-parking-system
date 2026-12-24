import { Injectable } from '@angular/core';

/** Vraća URL samo ako je http(s); sprečava preusmerenje na javascript:, data: i slično. */
export function safeRedirectUrl(url: string | null | undefined): string | null {
  if (!url) {
    return null;
  }
  try {
    const parsed = new URL(url);
    return parsed.protocol === 'http:' || parsed.protocol === 'https:' ? parsed.href : null;
  } catch {
    return null;
  }
}

/** Napušta formu i vraća kupca na PSP. Izdvojeno da testovi ne bi stvarno preusmeravali. */
@Injectable({ providedIn: 'root' })
export class Redirector {
  go(url: string): void {
    window.location.assign(url);
  }
}
