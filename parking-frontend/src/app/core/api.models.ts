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
  finalStatus: boolean;
  statusReason: string | null;
  zoneId: number;
  zoneCode: string;
  zoneName: string;
  vehicleId: number;
  registration: string;
  durationMinutes: number;
  amount: number;
  currency: string;
  /** samo dok porudžbina čeka plaćanje */
  paymentPageUrl: string | null;
  pspExpiresAt: string | null;
  pspTransactionId: string | null;
  paymentMethod: string | null;
  globalTransactionId: string | null;
  sessionId: number | null;
  sessionEndAt: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface Session {
  id: number;
  status: 'ACTIVE' | 'EXPIRED';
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
  pspTransactionId: string;
  globalTransactionId: string | null;
  remainingSeconds: number;
  serverTime: string;
}

/** Telo greške (ApiError), isto u svim servisima. */
export interface ApiError {
  status: number;
  error: string;
  message: string;
  fieldErrors?: { field: string; message: string }[];
}
