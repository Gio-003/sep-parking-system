/** Tipovi odgovora parking-backend-a (vidi parking-backend/README.md). */

export interface User {
  id: number;
  email: string;
  fullName: string;
  notifyBeforeMinutes: number;
}

export interface TokenResponse {
  accessToken: string;
  expiresAt: string;
  user: User;
}

export interface PriceRule {
  fromTime: string;
  toTime: string;
  pricePerHour: number;
}

export interface Zone {
  id: number;
  code: string;
  name: string;
  description: string | null;
  currency: string;
  minDurationMinutes: number;
  maxDurationMinutes: number;
  durationStepMinutes: number;
  /** npr. "pon–sub 07:00–21:00" */
  billingHours: string;
  extensionAllowed: boolean;
  maxExtensions: number;
  priceRules: PriceRule[];
  billingNow: boolean;
}

export interface QuoteOption {
  durationMinutes: number;
  amount: number;
  endAt: string;
}

export interface ZoneQuote {
  zoneId: number;
  currency: string;
  calculatedAt: string;
  options: QuoteOption[];
  unavailableReason: string | null;
}

export interface Vehicle {
  id: number;
  registration: string;
  displayRegistration: string;
  label: string | null;
}

export type OrderStatus =
  | 'CREATED'
  | 'PENDING'
  | 'PAID'
  | 'FAILED'
  | 'EXPIRED'
  | 'REFUND_PENDING'
  | 'REFUNDED';

export interface Order {
  merchantOrderId: string;
  type: 'NEW' | 'EXTENSION';
  status: OrderStatus;
  statusReason: string | null;
  zoneId: number;
  zoneCode: string;
  zoneName: string;
  registration: string;
  durationMinutes: number;
  amount: number;
  currency: string;
  /** samo dok porudžbina čeka plaćanje */
  paymentPageUrl: string | null;
  paymentMethod: string | null;
  sessionId: number | null;
  sessionEndAt: string | null;
  createdAt: string;
}

export interface Session {
  id: number;
  status: 'ACTIVE' | 'GRACE' | 'EXPIRED';
  zoneId: number;
  zoneCode: string;
  zoneName: string;
  vehicleId: number;
  registration: string;
  startAt: string;
  endAt: string;
  extensionCount: number;
  canExtend: boolean;
  amountPaid: number;
  currency: string;
  remainingSeconds: number;
}

export interface SessionPayment {
  merchantOrderId: string;
  type: 'NEW' | 'EXTENSION';
  status: OrderStatus;
  durationMinutes: number;
  amount: number;
  currency: string;
  paymentMethod: string | null;
  pspTransactionId: string | null;
  globalTransactionId: string | null;
  acquirerTimestamp: string | null;
  createdAt: string;
}

export interface SessionChange {
  fromStatus: 'ACTIVE' | 'GRACE' | 'EXPIRED' | null;
  toStatus: 'ACTIVE' | 'GRACE' | 'EXPIRED';
  endAt: string;
  reason: string | null;
  occurredAt: string;
}

/** Sesija sa uplatama i tragom promena (GET /api/sessions/{id}). */
export interface SessionDetail {
  session: Session;
  payments: SessionPayment[];
  history: SessionChange[];
}

/** Provera plaćanja kod PSP-a po GLOBAL_TRANSACTION_ID-u. */
export interface PaymentCheck {
  merchantOrderId: string;
  globalTransactionId: string;
  pspStatus: string | null;
  pspAmount: number | null;
  pspCurrency: string | null;
  confirmed: boolean;
  checkedAt: string;
}

/** Ponuda trajanja produženja (GET /api/sessions/{id}/extension-quote). */
export interface ExtensionQuote {
  sessionId: number;
  baseEndAt: string;
  currency: string;
  calculatedAt: string;
  maxDurationMinutes: number;
  options: { durationMinutes: number; amount: number; newEndAt: string }[];
  unavailableReason: string | null;
}

export interface Extension {
  merchantOrderId: string;
  status: string;
  durationMinutes: number;
  amount: number;
  currency: string;
  paymentPageUrl: string | null;
  sessionId: number;
}

/** Telo greške (ApiError), isto u svim servisima. */
export interface ApiError {
  status: number;
  error: string;
  message: string;
  fieldErrors?: { field: string; message: string }[];
  /** samo uz 409 kad produženje već čeka plaćanje */
  paymentPageUrl?: string | null;
}
