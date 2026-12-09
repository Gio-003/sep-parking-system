#!/usr/bin/env node
// Pozivi parking -> PSP sa API ključem (X-Merchant-Id + X-Api-Key iz scripts/e2e/.env).
//
//   node scripts/e2e/psp.mjs init [merchantOrderId] [iznos] [valuta]
//       POST /api/v1/transactions; bez ID-a pravi novi ORD-E2E-<vreme>. Iznos se šalje tačno
//       kako je napisan (npr. 250.00), kao JSON broj.
//   node scripts/e2e/psp.mjs status <merchantOrderId>
//       GET /api/v1/transactions?merchantOrderId=…
import { spawnSync } from 'node:child_process';
import { existsSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { loadEnv, required } from './env.mjs';

// PSP je na HTTPS-u sa sertifikatom internog CA-a (certs/ca.crt). Node ga čita samo pri startu
// (NODE_EXTRA_CA_CERTS), pa se skripta jednom ponovo pokreće sa tim podešavanjem.
const ca = fileURLToPath(new URL('../../certs/ca.crt', import.meta.url));
if (!process.env.NODE_EXTRA_CA_CERTS && existsSync(ca)) {
  const run = spawnSync(process.execPath, process.argv.slice(1), {
    stdio: 'inherit',
    env: { ...process.env, NODE_EXTRA_CA_CERTS: ca },
  });
  process.exit(run.status ?? 1);
}

const env = loadEnv();
const base = (env.PSP_URL ?? 'https://localhost:8443').replace(/\/$/, '');
const headers = {
  'X-Merchant-Id': required(env, 'PARKING_MERCHANT_ID'),
  'X-Api-Key': required(env, 'PARKING_API_KEY'),
};

async function show(res) {
  const text = await res.text();
  console.log(`HTTP ${res.status}`);
  // sirov tekst: JSON.parse bi pretvorio 250.00 u 250
  if (text) console.log(text);
  try {
    return JSON.parse(text);
  } catch {
    return null;
  }
}

const [command, ...args] = process.argv.slice(2);

if (command === 'init') {
  const stamp = new Date().toISOString().replace(/\D/g, '').slice(0, 14);
  const [orderId = `ORD-E2E-${stamp}`, amount = '250.00', currency = 'RSD'] = args;
  if (!/^\d+(\.\d{1,2})?$/.test(amount)) {
    console.error('Iznos mora biti broj sa najviše 2 decimale, npr. 250.00');
    process.exit(2);
  }
  // iznos se ubacuje kao tekst, da ga JS ne pretvori u 250 ili 0.30000000000000004
  const body = `{"merchantOrderId":${JSON.stringify(orderId)},"amount":${amount},"currency":${JSON.stringify(currency)},"merchantTimestamp":${JSON.stringify(new Date().toISOString())}}`;
  console.log(`POST ${base}/api/v1/transactions  ${body}`);
  const res = await fetch(`${base}/api/v1/transactions`, {
    method: 'POST',
    headers: { ...headers, 'Content-Type': 'application/json' },
    body,
  });
  const result = await show(res);
  if (result?.paymentPageUrl) {
    console.log(`\nOtvori u browseru: ${result.paymentPageUrl}`);
  }
} else if (command === 'status' && args[0]) {
  const res = await fetch(
    `${base}/api/v1/transactions?merchantOrderId=${encodeURIComponent(args[0])}`,
    { headers },
  );
  await show(res);
} else {
  console.error('Upotreba: node scripts/e2e/psp.mjs init [merchantOrderId] [iznos] [valuta]');
  console.error('          node scripts/e2e/psp.mjs status <merchantOrderId>');
  process.exit(2);
}
