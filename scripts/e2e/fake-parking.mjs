#!/usr/bin/env node
// Lažni parking za ručni end-to-end test: prima webhook PSP-a, proverava potpis kao pravi
// parking (docs/parking-psp-api.md, "Provera potpisa"), loguje telo i služi stranice na koje
// PSP vraća kupca (successUrl, failedUrl, errorUrl).
//
//   node scripts/e2e/fake-parking.mjs            # port iz PARKING_PORT (podrazumevano 8085)
//   PARKING_FAIL=503 node scripts/e2e/fake-parking.mjs   # webhook uvek odgovara 503 (test ponavljanja)
//
// Tajna: PARKING_WEBHOOK_SECRET iz scripts/e2e/.env. Bez nje se potpis ne proverava (upozorenje).
import { createHmac, timingSafeEqual } from 'node:crypto';
import { createServer } from 'node:http';
import { loadEnv } from './env.mjs';

const env = loadEnv();
const port = Number(env.PARKING_PORT ?? 8085);
const secret = env.PARKING_WEBHOOK_SECRET ?? '';
const failStatus = env.PARKING_FAIL ? Number(env.PARKING_FAIL) : null;
const WEBHOOK_PATH = '/api/payments/webhook';
const TOLERANCE_S = 300;

/** eventId -> broj prijema; isti događaj može stići više puta */
const seen = new Map();
/** merchantOrderId -> poslednji primljeni status (za stranice povratka) */
const orders = new Map();

const now = () => new Date().toLocaleString('sv-SE', { hour12: false }) + '.' + String(Date.now() % 1000).padStart(3, '0');
const log = (...args) => console.log(`[${now()}]`, ...args);

/** null ako je potpis ispravan, inače razlog */
function verify(header, rawBody) {
  if (!secret) return null;
  if (!header) return 'nema X-PSP-Signature';
  const parts = Object.fromEntries(
    header.split(',').map((p) => p.split('=', 2).map((s) => s.trim())).filter((kv) => kv.length === 2),
  );
  const { t, v1 } = parts;
  if (!t || !v1 || !/^\d{1,12}$/.test(t)) return 'neispravno zaglavlje potpisa';
  const skew = Math.abs(Math.floor(Date.now() / 1000) - Number(t));
  if (skew > TOLERANCE_S) return `t odstupa ${skew} s (dozvoljeno ${TOLERANCE_S})`;
  const expected = createHmac('sha256', secret).update(`${t}.`).update(rawBody).digest('hex');
  const a = Buffer.from(expected, 'ascii');
  const b = Buffer.from(v1, 'ascii');
  if (a.length !== b.length || !timingSafeEqual(a, b)) return 'potpis se ne poklapa';
  return null;
}

function page(res, status, title, body) {
  res.writeHead(status, { 'Content-Type': 'text/html; charset=utf-8' });
  res.end(`<!doctype html><meta charset="utf-8"><title>${title}</title>
<body style="font-family:system-ui;max-width:560px;margin:40px auto">
<h1>Lažni parking: ${title}</h1>${body}</body>`);
}

const escape = (s) => String(s).replace(/[&<>"']/g, (c) => `&#${c.charCodeAt(0)};`);

function onWebhook(req, res, rawBody) {
  const eventId = req.headers['x-psp-event-id'];
  const count = (seen.get(eventId) ?? 0) + 1;
  seen.set(eventId, count);
  if (failStatus) {
    log(`WEBHOOK eventId=${eventId} (prijem #${count}) -> namerno ${failStatus} (PARKING_FAIL)`);
    res.writeHead(failStatus).end();
    return;
  }
  const problem = verify(req.headers['x-psp-signature'], rawBody);
  if (problem) {
    log(`WEBHOOK eventId=${eventId} ODBIJEN 401: ${problem}`);
    res.writeHead(401).end();
    return;
  }
  let event;
  try {
    event = JSON.parse(rawBody.toString('utf8'));
  } catch {
    log(`WEBHOOK eventId=${eventId} telo nije JSON -> 400`);
    res.writeHead(400).end();
    return;
  }
  const signature = secret ? 'potpis OK' : 'POTPIS NIJE PROVEREN (nema PARKING_WEBHOOK_SECRET)';
  const repeat = count > 1 ? `, PONOVLJEN (prijem #${count})` : '';
  log(`WEBHOOK ${event.status} order=${event.merchantOrderId} eventId=${eventId} (${signature}${repeat})`);
  console.log(rawBody.toString('utf8')); // sirovo telo: JSON.parse bi 250.00 pretvorio u 250
  orders.set(event.merchantOrderId, event.status);
  res.writeHead(200).end();
}

function onReturn(res, kind, url) {
  const order = url.searchParams.get('merchantOrderId') ?? '';
  const pending = url.searchParams.get('status') === 'pending';
  const known = orders.get(order) ?? 'webhook još nije stigao';
  log(`POVRATAK KUPCA ${kind} order=${order}${pending ? ' status=pending' : ''}`);
  page(res, 200, kind, `<p>Porudžbina: <b>${escape(order)}</b></p>
<p>Preusmerenje (samo za prikaz): <b>${escape(kind)}${pending ? ', status=pending' : ''}</b></p>
<p>Status iz webhook-a (jedini kome parking veruje): <b>${escape(known)}</b></p>`);
}

createServer((req, res) => {
  const chunks = [];
  req.on('data', (c) => chunks.push(c));
  req.on('end', () => {
    const url = new URL(req.url ?? '/', `http://localhost:${port}`);
    if (req.method === 'POST' && url.pathname === WEBHOOK_PATH) {
      onWebhook(req, res, Buffer.concat(chunks));
    } else if (req.method === 'GET' && url.pathname.startsWith('/placanje/')) {
      onReturn(res, url.pathname.slice('/placanje/'.length), url);
    } else {
      res.writeHead(404).end();
    }
  });
}).listen(port, () => {
  log(`Lažni parking na http://localhost:${port}`);
  log(`  webhook:  POST http://localhost:${port}${WEBHOOK_PATH}`);
  log(`  povratak: http://localhost:${port}/placanje/{uspeh|neuspeh|greska}`);
  if (!secret) log('UPOZORENJE: PARKING_WEBHOOK_SECRET nije podešen, potpis se ne proverava');
  if (failStatus) log(`PARKING_FAIL=${failStatus}: svaki webhook dobija ${failStatus}`);
});
