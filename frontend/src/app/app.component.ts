import { Component, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { ApiService } from './api.service';
import {
  computeSplitPreview,
  DashboardSummary,
  formatCents,
  LedgerEntry,
  Order,
  OutboxEvent,
  Seller,
  SettlementBatch
} from './models';

@Component({
  selector: 'app-root',
  standalone: true,
  imports: [CommonModule, FormsModule],
  template: `
    <div class="container">
      <header>
        <div>
          <h1 style="margin:0;font-size:22px">Marketplace Split &amp; Settlement</h1>
          <small style="color:var(--muted)">Integer-cents double-entry ledger, batch payouts, partial refunds &amp; Kafka outbox</small>
        </div>
        <div class="row">
          <input type="password" [(ngModel)]="apiKeyInput" placeholder="Enter X-API-Key" />
          <button (click)="connect()">Connect</button>
        </div>
      </header>

      @if (errorMsg()) {
        <div class="error">{{ errorMsg() }}</div>
      }
      @if (okMsg()) {
        <div class="ok">{{ okMsg() }}</div>
      }

      @if (summary(); as s) {
        <div class="grid">
          <div class="card"><div class="kpi-label">Sellers</div><div class="kpi-val">{{ s.totalSellers }}</div></div>
          <div class="card"><div class="kpi-label">Available Payable</div><div class="kpi-val">{{ fmt(s.totalAvailableBalanceCents) }}</div></div>
          <div class="card"><div class="kpi-label">Total Settled</div><div class="kpi-val">{{ fmt(s.totalSettledCents) }}</div></div>
          <div class="card"><div class="kpi-label">Orders</div><div class="kpi-val">{{ s.totalOrders }}</div></div>
          <div class="card"><div class="kpi-label">Outbox (Pending / Published)</div><div class="kpi-val">{{ s.pendingOutboxEvents }} / {{ s.publishedOutboxEvents }}</div></div>
        </div>
      }

      <div class="tabs">
        <button [class.active]="tab() === 'sellers'" (click)="tab.set('sellers')">Sellers</button>
        <button [class.active]="tab() === 'orders'" (click)="tab.set('orders')">Orders &amp; Refunds</button>
        <button [class.active]="tab() === 'batches'" (click)="tab.set('batches')">Settlement Batches</button>
        <button [class.active]="tab() === 'ledger'" (click)="tab.set('ledger')">Double-Entry Ledger</button>
        <button [class.active]="tab() === 'outbox'" (click)="tab.set('outbox')">Kafka Outbox</button>
      </div>

      @if (tab() === 'sellers') {
        <div class="card">
          <h3 style="margin-top:0">Register Seller</h3>
          <div class="row">
            <input [(ngModel)]="sellerCode" placeholder="SEL-ALPHA" />
            <input [(ngModel)]="sellerName" placeholder="Alpha Store" />
            <input type="number" [(ngModel)]="commissionBps" placeholder="Commission bps (e.g. 1000)" />
            <button (click)="addSeller()">Create Seller</button>
          </div>
        </div>
        <div class="card">
          <table>
            <thead><tr><th>Code</th><th>Name</th><th>Fee (bps)</th><th>Available</th><th>Total Settled</th></tr></thead>
            <tbody>
              @for (s of sellers(); track s.id) {
                <tr>
                  <td><strong>{{ s.sellerCode }}</strong></td>
                  <td>{{ s.name }}</td>
                  <td>{{ s.commissionBps }} ({{ (s.commissionBps / 100).toFixed(2) }}%)</td>
                  <td>{{ fmt(s.availableBalanceCents) }}</td>
                  <td>{{ fmt(s.totalSettledCents) }}</td>
                </tr>
              }
            </tbody>
          </table>
        </div>
      }

      @if (tab() === 'orders') {
        <div class="card">
          <h3 style="margin-top:0">Create Split Order (USD)</h3>
          <div class="row">
            <input [(ngModel)]="buyerId" placeholder="BUYER-1" />
            <input [(ngModel)]="orderSellerCode" placeholder="Seller Code" />
            <input [(ngModel)]="orderDesc" placeholder="Item description" />
            <input type="number" [(ngModel)]="orderGrossCents" placeholder="Gross cents (e.g. 10000)" />
            <button (click)="submitOrder()">Capture Order</button>
          </div>
          <small style="color:var(--muted)">
            Preview ({{ (selectedCommissionBps() / 100).toFixed(2) }}%): fee {{ fmt(preview().platformFeeCents) }} / seller net {{ fmt(preview().sellerNetCents) }}
          </small>
        </div>
        <div class="card">
          <h3 style="margin-top:0">Issue Partial Refund</h3>
          <div class="row">
            <input [(ngModel)]="refundOrderCode" placeholder="Order Code (ORD-...)" />
            <input type="number" [(ngModel)]="refundItemId" placeholder="Item ID" />
            <input type="number" [(ngModel)]="refundAmountCents" placeholder="Refund cents" />
            <input [(ngModel)]="refundReason" placeholder="Reason" />
            <button class="secondary" (click)="submitRefund()">Refund Item</button>
          </div>
        </div>
        <div class="card">
          <table>
            <thead><tr><th>Order</th><th>Buyer</th><th>Gross</th><th>Platform Fee</th><th>Seller Net</th><th>Refunded</th><th>Items (ID / Remaining)</th><th>Status</th></tr></thead>
            <tbody>
              @for (o of orders(); track o.orderCode) {
                <tr>
                  <td><strong>{{ o.orderCode }}</strong></td>
                  <td>{{ o.buyerId }}</td>
                  <td>{{ fmt(o.totalGrossCents) }}</td>
                  <td>{{ fmt(o.totalPlatformFeeCents) }}</td>
                  <td>{{ fmt(o.totalSellerNetCents) }}</td>
                  <td>{{ fmt(o.totalRefundedCents) }}</td>
                  <td>
                    @for (it of o.items; track it.itemId) {
                      <div>#{{ it.itemId }} ({{ it.sellerCode }}): {{ fmt(it.remainingGrossCents) }} left</div>
                    }
                  </td>
                  <td>{{ o.status }}</td>
                </tr>
              }
            </tbody>
          </table>
        </div>
      }

      @if (tab() === 'batches') {
        <div class="card">
          <div class="row" style="justify-content:space-between">
            <h3 style="margin:0">Settlement Batches</h3>
            <button (click)="executeBatch()">Run Batch Payout Now</button>
          </div>
        </div>
        <div class="card">
          <table>
            <thead><tr><th>Batch</th><th>Sellers</th><th>Total Payout</th><th>Status</th><th>Created</th></tr></thead>
            <tbody>
              @for (b of batches(); track b.batchCode) {
                <tr>
                  <td><strong>{{ b.batchCode }}</strong></td>
                  <td>{{ b.sellerCount }}</td>
                  <td>{{ fmt(b.totalPayoutCents) }}</td>
                  <td>{{ b.status }}</td>
                  <td>{{ b.createdAt }}</td>
                </tr>
              }
            </tbody>
          </table>
        </div>
      }

      @if (tab() === 'ledger') {
        <div class="card">
          <table>
            <thead><tr><th>Ref</th><th>Account</th><th>Type</th><th>Amount</th><th>Description</th></tr></thead>
            <tbody>
              @for (l of ledger(); track l.id) {
                <tr>
                  <td>{{ l.transactionRef }}</td>
                  <td>{{ l.accountCode }}</td>
                  <td><strong>{{ l.entryType }}</strong></td>
                  <td>{{ fmt(l.amountCents) }}</td>
                  <td>{{ l.description }}</td>
                </tr>
              }
            </tbody>
          </table>
        </div>
      }

      @if (tab() === 'outbox') {
        <div class="card">
          <table>
            <thead><tr><th>Event ID</th><th>Aggregate</th><th>Type</th><th>Status</th><th>Attempts</th></tr></thead>
            <tbody>
              @for (e of outbox(); track e.eventId) {
                <tr>
                  <td>{{ e.eventId }}</td>
                  <td>{{ e.aggregateType }} / {{ e.aggregateId }}</td>
                  <td>{{ e.eventType }}</td>
                  <td><strong>{{ e.status }}</strong></td>
                  <td>{{ e.attempts }}</td>
                </tr>
              }
            </tbody>
          </table>
        </div>
      }
    </div>
  `
})
export class AppComponent {
  apiKeyInput = '';
  tab = signal<'sellers' | 'orders' | 'batches' | 'ledger' | 'outbox'>('sellers');
  summary = signal<DashboardSummary | null>(null);
  sellers = signal<Seller[]>([]);
  orders = signal<Order[]>([]);
  batches = signal<SettlementBatch[]>([]);
  ledger = signal<LedgerEntry[]>([]);
  outbox = signal<OutboxEvent[]>([]);
  errorMsg = signal('');
  okMsg = signal('');

  sellerCode = '';
  sellerName = '';
  commissionBps = 1000;

  buyerId = 'BUYER-100';
  orderSellerCode = '';
  orderDesc = 'Marketplace Item';
  orderGrossCents = 10000;

  refundOrderCode = '';
  refundItemId = 0;
  refundAmountCents = 1000;
  refundReason = 'Customer partial return';

  constructor(private readonly api: ApiService) {}

  fmt(cents: number): string {
    return formatCents(cents);
  }

  selectedCommissionBps(): number {
    const code = this.orderSellerCode.trim().toUpperCase();
    const match = this.sellers().find((s) => s.sellerCode.toUpperCase() === code);
    return match ? match.commissionBps : 1000;
  }

  preview() {
    return computeSplitPreview(Number(this.orderGrossCents), this.selectedCommissionBps());
  }

  connect(): void {
    this.api.setApiKey(this.apiKeyInput);
    this.refreshAll();
  }

  refreshAll(): void {
    this.errorMsg.set('');
    this.api.summary().subscribe({
      next: (s) => this.summary.set(s),
      error: (e) => this.errorMsg.set(e?.error?.detail ?? 'Unauthorized or backend unreachable')
    });
    this.api.listSellers().subscribe({ next: (d) => this.sellers.set(d), error: () => {} });
    this.api.listOrders().subscribe({ next: (d) => this.orders.set(d.items), error: () => {} });
    this.api.listBatches().subscribe({ next: (d) => this.batches.set(d.items), error: () => {} });
    this.api.listLedger().subscribe({ next: (d) => this.ledger.set(d.items), error: () => {} });
    this.api.listOutbox().subscribe({ next: (d) => this.outbox.set(d), error: () => {} });
  }

  addSeller(): void {
    this.errorMsg.set('');
    this.okMsg.set('');
    this.api.createSeller({
      sellerCode: this.sellerCode,
      name: this.sellerName,
      commissionBps: Number(this.commissionBps)
    }).subscribe({
      next: (s) => {
        this.okMsg.set(`Seller ${s.sellerCode} registered`);
        this.sellerCode = '';
        this.sellerName = '';
        this.refreshAll();
      },
      error: (e) => this.errorMsg.set(e?.error?.detail ?? 'Failed to create seller')
    });
  }

  submitOrder(): void {
    this.errorMsg.set('');
    this.okMsg.set('');
    const idem = `ui-ord-${Date.now()}-${Math.random().toString(36).slice(2, 8)}`;
    this.api.createOrder({
      buyerId: this.buyerId,
      currency: 'USD',
      items: [{ sellerCode: this.orderSellerCode, description: this.orderDesc, grossAmountCents: Number(this.orderGrossCents) }]
    }, idem).subscribe({
      next: (o) => {
        this.okMsg.set(`Order ${o.orderCode} captured`);
        this.refreshAll();
      },
      error: (e) => this.errorMsg.set(e?.error?.detail ?? 'Failed to create order')
    });
  }

  submitRefund(): void {
    this.errorMsg.set('');
    this.okMsg.set('');
    const idem = `ui-ref-${Date.now()}-${Math.random().toString(36).slice(2, 8)}`;
    this.api.refundItem(this.refundOrderCode.trim(), {
      orderItemId: Number(this.refundItemId),
      refundAmountCents: Number(this.refundAmountCents),
      reason: this.refundReason
    }, idem).subscribe({
      next: () => {
        this.okMsg.set(`Partial refund recorded for ${this.refundOrderCode}`);
        this.refreshAll();
      },
      error: (e) => this.errorMsg.set(e?.error?.detail ?? 'Failed to issue refund')
    });
  }

  executeBatch(): void {
    this.errorMsg.set('');
    this.okMsg.set('');
    const idem = `ui-batch-${Date.now()}-${Math.random().toString(36).slice(2, 8)}`;
    this.api.runBatch(idem).subscribe({
      next: (b) => {
        this.okMsg.set(`Settlement batch ${b.batchCode} settled ${formatCents(b.totalPayoutCents)}`);
        this.refreshAll();
      },
      error: (e) => this.errorMsg.set(e?.error?.detail ?? 'Failed to run settlement batch')
    });
  }
}
