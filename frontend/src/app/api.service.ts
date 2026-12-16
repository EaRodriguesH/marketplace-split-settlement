import { Injectable } from '@angular/core';
import { HttpClient, HttpHeaders } from '@angular/common/http';
import { Observable } from 'rxjs';
import {
  DashboardSummary,
  LedgerEntry,
  Order,
  OutboxEvent,
  PagedResponse,
  Seller,
  SettlementBatch
} from './models';

@Injectable({ providedIn: 'root' })
export class ApiService {
  private apiKey = '';

  constructor(private readonly http: HttpClient) {}

  setApiKey(key: string): void {
    this.apiKey = key.trim();
  }

  private headers(idempotencyKey?: string): HttpHeaders {
    let h = new HttpHeaders({ 'X-API-Key': this.apiKey });
    if (idempotencyKey) {
      h = h.set('Idempotency-Key', idempotencyKey);
    }
    return h;
  }

  summary(): Observable<DashboardSummary> {
    return this.http.get<DashboardSummary>('/api/v1/dashboard/summary', { headers: this.headers() });
  }

  listSellers(): Observable<Seller[]> {
    return this.http.get<Seller[]>('/api/v1/sellers', { headers: this.headers() });
  }

  createSeller(body: { sellerCode: string; name: string; commissionBps: number }): Observable<Seller> {
    return this.http.post<Seller>('/api/v1/sellers', body, { headers: this.headers() });
  }

  listOrders(): Observable<PagedResponse<Order>> {
    return this.http.get<PagedResponse<Order>>('/api/v1/orders?page=0&size=25', { headers: this.headers() });
  }

  createOrder(body: {
    buyerId: string;
    currency: string;
    items: { sellerCode: string; description: string; grossAmountCents: number }[];
  }, idempotencyKey: string): Observable<Order> {
    return this.http.post<Order>('/api/v1/orders', body, { headers: this.headers(idempotencyKey) });
  }

  refundItem(orderCode: string, body: { orderItemId: number; refundAmountCents: number; reason: string }, idempotencyKey: string): Observable<unknown> {
    return this.http.post(`/api/v1/orders/${encodeURIComponent(orderCode)}/refunds`, body, { headers: this.headers(idempotencyKey) });
  }

  listBatches(): Observable<PagedResponse<SettlementBatch>> {
    return this.http.get<PagedResponse<SettlementBatch>>('/api/v1/settlements/batches?page=0&size=20', { headers: this.headers() });
  }

  runBatch(idempotencyKey: string): Observable<SettlementBatch> {
    return this.http.post<SettlementBatch>('/api/v1/settlements/batches', { currency: 'USD' }, { headers: this.headers(idempotencyKey) });
  }

  listLedger(): Observable<PagedResponse<LedgerEntry>> {
    return this.http.get<PagedResponse<LedgerEntry>>('/api/v1/ledger?page=0&size=50', { headers: this.headers() });
  }

  listOutbox(): Observable<OutboxEvent[]> {
    return this.http.get<OutboxEvent[]>('/api/v1/outbox', { headers: this.headers() });
  }
}
