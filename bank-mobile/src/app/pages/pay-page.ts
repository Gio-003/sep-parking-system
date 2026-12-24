import { DecimalPipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, DestroyRef, ElementRef, inject, signal, viewChild } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { BankApiService, errorMessage, QrPayResult, QrPreview } from '../core/bank-api.service';
import { decodeFile, decodeImageData } from '../core/qr-decoder';
import { SessionService } from '../core/session';

/** koliko često se kadar kamere proverava za QR kod */
const SCAN_INTERVAL_MS = 200;

/**
 * scan: čeka QR kod (kamera, fotografija ili zalepljen tekst); checking: banka proverava kod;
 * confirm: prikaz pre potvrde; paying: plaćanje u toku; done: ishod.
 */
type State = 'scan' | 'checking' | 'confirm' | 'paying' | 'done';

/**
 * IPS skeniraj i plati: kod se čita kamerom (ili sa fotografije, ili se zalepi tekst), banka ga
 * proverava ({@code /qr/preview}) i prikazuje primaoca i iznos, a klijent potvrđuje plaćanje sa
 * svog računa. Iznos se ne može menjati: plaća se tačno nalog iz QR koda.
 */
@Component({
  selector: 'app-pay-page',
  imports: [DecimalPipe, FormsModule, RouterLink],
  templateUrl: './pay-page.html',
  styleUrl: './pay-page.css',
})
export class PayPage {
  private readonly api = inject(BankApiService);
  private readonly session = inject(SessionService);
  private readonly router = inject(Router);

  private readonly video = viewChild<ElementRef<HTMLVideoElement>>('video');

  protected readonly state = signal<State>('scan');
  protected readonly cameraOn = signal(false);
  protected readonly cameraError = signal<string | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly preview = signal<QrPreview | null>(null);
  protected readonly result = signal<QrPayResult | null>(null);
  protected pasted = '';

  private stream: MediaStream | null = null;
  private scanTimer: ReturnType<typeof setInterval> | null = null;

  constructor() {
    inject(DestroyRef).onDestroy(() => this.stopCamera());
  }

  // --- unos koda ---

  protected async startCamera(): Promise<void> {
    this.cameraError.set(null);
    if (!navigator.mediaDevices?.getUserMedia) {
      this.cameraError.set('Kamera nije dostupna u ovom pregledaču (potreban je HTTPS). Fotografišite QR kod.');
      return;
    }
    try {
      this.stream = await navigator.mediaDevices.getUserMedia({ video: { facingMode: 'environment' }, audio: false });
    } catch {
      this.cameraError.set('Pristup kameri nije dozvoljen. Fotografišite QR kod ili zalepite njegov sadržaj.');
      return;
    }
    this.cameraOn.set(true);
    // video element se pojavljuje tek posle promene stanja
    setTimeout(() => this.attachStream());
  }

  private attachStream(): void {
    const video = this.video()?.nativeElement;
    if (!video || !this.stream) {
      return;
    }
    video.srcObject = this.stream;
    void video.play();
    const canvas = document.createElement('canvas');
    const ctx = canvas.getContext('2d', { willReadFrequently: true });
    this.scanTimer = setInterval(() => {
      if (!ctx || video.readyState < video.HAVE_ENOUGH_DATA) {
        return;
      }
      canvas.width = video.videoWidth;
      canvas.height = video.videoHeight;
      ctx.drawImage(video, 0, 0);
      const payload = decodeImageData(ctx.getImageData(0, 0, canvas.width, canvas.height));
      if (payload) {
        this.stopCamera();
        this.check(payload);
      }
    }, SCAN_INTERVAL_MS);
  }

  protected async onPhoto(event: Event): Promise<void> {
    const input = event.target as HTMLInputElement;
    const file = input.files?.[0];
    input.value = '';
    if (!file) {
      return;
    }
    this.error.set(null);
    const payload = await decodeFile(file).catch(() => null);
    if (payload) {
      this.check(payload);
    } else {
      this.error.set('Na slici nije pronađen QR kod. Pokušajte ponovo, bliže i oštrije.');
    }
  }

  protected checkPasted(): void {
    if (this.pasted.trim()) {
      this.check(this.pasted.trim());
    }
  }

  // --- provera i plaćanje ---

  private check(payload: string): void {
    this.error.set(null);
    this.state.set('checking');
    this.api.preview(payload).subscribe({
      next: (p) => {
        this.preview.set(p);
        this.state.set('confirm');
      },
      error: (e: HttpErrorResponse) => this.fail(e),
    });
  }

  protected pay(): void {
    const p = this.preview();
    // zaključavanje: dok plaćanje traje, novi klikovi se ignorišu (banka ionako dozvoljava jedan pokušaj)
    if (!p || this.state() !== 'confirm') {
      return;
    }
    this.state.set('paying');
    this.api.pay(p.paymentId).subscribe({
      next: (r) => {
        this.result.set(r);
        this.state.set('done');
      },
      error: (e: HttpErrorResponse) => this.fail(e),
    });
  }

  protected again(): void {
    this.preview.set(null);
    this.result.set(null);
    this.error.set(null);
    this.pasted = '';
    this.state.set('scan');
  }

  private fail(e: HttpErrorResponse): void {
    if (e.status === 401) {
      this.session.clear();
      this.router.navigate(['/prijava']);
      return;
    }
    this.error.set(errorMessage(e));
    this.preview.set(null);
    this.state.set('scan');
  }

  private stopCamera(): void {
    if (this.scanTimer !== null) {
      clearInterval(this.scanTimer);
      this.scanTimer = null;
    }
    this.stream?.getTracks().forEach((t) => t.stop());
    this.stream = null;
    this.cameraOn.set(false);
  }
}
