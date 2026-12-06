import { registerLocaleData } from '@angular/common';
import { provideHttpClient } from '@angular/common/http';
import localeSrLatn from '@angular/common/locales/sr-Latn';
import {
  ApplicationConfig,
  inject,
  LOCALE_ID,
  provideAppInitializer,
  provideBrowserGlobalErrorListeners,
  provideZoneChangeDetection,
} from '@angular/core';
import { provideRouter } from '@angular/router';

import { routes } from './app.routes';
import { AppConfig } from './config/app-config';

// iznosi se prikazuju kao 1.464,38
registerLocaleData(localeSrLatn);

export const appConfig: ApplicationConfig = {
  providers: [
    provideBrowserGlobalErrorListeners(),
    provideZoneChangeDetection({ eventCoalescing: true }),
    provideRouter(routes),
    provideHttpClient(),
    // adresa API-ja iz config.json, pre prvog prikaza stranice
    provideAppInitializer(() => inject(AppConfig).load()),
    { provide: LOCALE_ID, useValue: 'sr-Latn' },
  ],
};
