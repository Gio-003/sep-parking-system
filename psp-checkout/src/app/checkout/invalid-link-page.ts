import { Component } from '@angular/core';

/** Bilo koja adresa osim /checkout/:pspTransactionId. */
@Component({
  selector: 'app-invalid-link-page',
  template: `
    <section class="card notice" data-testid="unavailable">
      <h1>Neispravan link za plaćanje</h1>
      <p>Vratite se na prodavca i pokrenite plaćanje ponovo.</p>
    </section>
  `,
})
export class InvalidLinkPage {}
