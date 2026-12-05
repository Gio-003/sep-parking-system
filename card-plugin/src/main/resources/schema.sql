-- STAN (System Trace Audit Number) za zahteve prema banci: 6 cifara, kreće ispočetka posle 999999.
-- Jedinstvenost prema banci obezbeđuje trojka acquirerMerchantId + STAN + PSP_TIMESTAMP,
-- pa ponavljanje STAN-a posle punog kruga nije problem.
-- Sintaksa radi i na PostgreSQL-u i na H2 (testovi).
CREATE SEQUENCE IF NOT EXISTS card_stan_seq START WITH 1 INCREMENT BY 1 MINVALUE 1 MAXVALUE 999999 CYCLE;
