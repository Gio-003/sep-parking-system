// Učitava scripts/e2e/.env (KLJUČ=vrednost po redu); prave env varijable imaju prednost.
import { existsSync, readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const file = join(dirname(fileURLToPath(import.meta.url)), '.env');

export function loadEnv() {
  const values = {};
  if (existsSync(file)) {
    for (const raw of readFileSync(file, 'utf8').split(/\r?\n/)) {
      const line = raw.trim();
      if (!line || line.startsWith('#') || !line.includes('=')) continue;
      const i = line.indexOf('=');
      values[line.slice(0, i).trim()] = line.slice(i + 1).trim();
    }
  }
  const fromProcess = Object.entries(process.env).filter(
    ([k]) => k.startsWith('PARKING_') || k === 'PSP_URL',
  );
  return { ...values, ...Object.fromEntries(fromProcess) };
}

export function required(env, name) {
  const value = env[name];
  if (!value) {
    console.error(`Nedostaje ${name} (scripts/e2e/.env ili env varijabla; šablon: .env.example)`);
    process.exit(2);
  }
  return value;
}
