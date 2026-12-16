export interface Seller {
  id: number;
  sellerCode: string;
  name: string;
  commissionBps: number;
  availableBalanceCents: number;
  totalSettledCents: number;
  active: boolean;
  createdAt: string;
}

export interface SplitItem {
  itemId: number;
  sellerCode: string;
  description: string;
  commissionBps: number;
  grossAmountCents: number;
  platformFeeCents: number;
  sellerNetCents: number;
  refundedGrossCents: number;
  remainingGrossCents: number;
}

export interface Order {
  orderCode: string;
  buyerId: string;
  currency: string;
  totalGrossCents: number;
  totalPlatformFeeCents: number;
  totalSellerNetCents: number;
  totalRefundedCents: number;
  status: string;
  items: SplitItem[];
  createdAt: string;
}

export interface SettlementBatch {
  batchCode: string;
  currency: string;
  totalPayoutCents: number;
  sellerCount: number;
  status: string;
  payouts: { sellerCode: string; payoutAmountCents: number }[];
  createdAt: string;
}

export interface LedgerEntry {
  id: number;
  transactionRef: string;
  accountCode: string;
  entryType: string;
  amountCents: number;
  currency: string;
  description: string;
  createdAt: string;
}

export interface OutboxEvent {
  eventId: string;
  aggregateType: string;
  aggregateId: string;
  eventType: string;
  status: string;
  attempts: number;
  lastError: string | null;
  createdAt: string;
  publishedAt: string | null;
}

export interface DashboardSummary {
  totalSellers: number;
  totalAvailableBalanceCents: number;
  totalSettledCents: number;
  totalOrders: number;
  pendingOutboxEvents: number;
  publishedOutboxEvents: number;
}

export interface PagedResponse<T> {
  items: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export function formatCents(cents: number): string {
  const sign = cents < 0 ? '-' : '';
  const abs = Math.abs(Math.trunc(cents));
  const dollars = Math.floor(abs / 100);
  const rem = String(abs % 100).padStart(2, '0');
  return `${sign}$${dollars.toLocaleString('en-US')}.${rem}`;
}

export function computeSplitPreview(grossCents: number, commissionBps: number): {
  platformFeeCents: number;
  sellerNetCents: number;
} {
  if (!Number.isInteger(grossCents) || grossCents <= 0 || !Number.isInteger(commissionBps) || commissionBps < 0 || commissionBps > 5000) {
    return { platformFeeCents: 0, sellerNetCents: 0 };
  }
  const fee = Math.floor((grossCents * commissionBps) / 10000);
  return { platformFeeCents: fee, sellerNetCents: grossCents - fee };
}
