import { registerLocaleData } from '@angular/common';
import { provideHttpClient } from '@angular/common/http';
import localeSrLatn from '@angular/common/locales/sr-Latn';
import {
  ApplicationConfig,
  LOCALE_ID,
  provideBrowserGlobalErrorListeners,
  provideZoneChangeDetection,
} from '@angular/core';
import { provideRouter } from '@angular/router';

import { routes } from './app.routes';

// iznosi se prikazuju kao 1.464,38
registerLocaleData(localeSrLatn);

export const appConfig: ApplicationConfig = {
  providers: [
    provideBrowserGlobalErrorListeners(),
    provideZoneChangeDetection({ eventCoalescing: true }),
    provideRouter(routes),
    provideHttpClient(),
    { provide: LOCALE_ID, useValue: 'sr-Latn' },
  ],
};
