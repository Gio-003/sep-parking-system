import { Component } from '@angular/core';
import { RouterLink } from '@angular/router';

@Component({
  selector: 'app-not-found-page',
  imports: [RouterLink],
  template: `
    <main class="page narrow">
      <section class="card notice" data-testid="not-found">
        <h1>Stranica ne postoji</h1>
        <a class="button secondary" routerLink="/">Na početnu</a>
      </section>
    </main>
  `,
})
export class NotFoundPage {}
