import jsQR from 'jsqr';

/** Sadržaj QR koda sa slike (kadar kamere), ili null ako na slici nema čitljivog koda. */
export function decodeImageData(image: ImageData): string | null {
  const code = jsQR(image.data, image.width, image.height, { inversionAttempts: 'dontInvert' });
  return code?.data ? code.data : null;
}

/** Sadržaj QR koda sa fotografije (iOS: "Fotografiši QR kod" kad kamera u browser-u nije dostupna). */
export async function decodeFile(file: Blob): Promise<string | null> {
  const bitmap = await createImageBitmap(file);
  // velike fotografije se smanjuju: brže čitanje, a QR ostaje čitljiv
  const scale = Math.min(1, 1600 / Math.max(bitmap.width, bitmap.height));
  const canvas = document.createElement('canvas');
  canvas.width = Math.round(bitmap.width * scale);
  canvas.height = Math.round(bitmap.height * scale);
  const ctx = canvas.getContext('2d', { willReadFrequently: true });
  if (!ctx) {
    return null;
  }
  ctx.drawImage(bitmap, 0, 0, canvas.width, canvas.height);
  bitmap.close();
  return decodeImageData(ctx.getImageData(0, 0, canvas.width, canvas.height));
}
