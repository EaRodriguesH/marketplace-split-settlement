package com.portfolio.marketplace.web;

import com.portfolio.marketplace.service.MarketplaceSettlementService;
import com.portfolio.marketplace.service.OutboxRelayService;
import com.portfolio.marketplace.web.dto.MarketplaceDtos.*;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1")
public class MarketplaceController {

    private final MarketplaceSettlementService service;
    private final OutboxRelayService outboxRelay;

    public MarketplaceController(MarketplaceSettlementService service, OutboxRelayService outboxRelay) {
        this.service = service;
        this.outboxRelay = outboxRelay;
    }

    @PostMapping("/sellers")
    @ResponseStatus(HttpStatus.CREATED)
    public SellerResponse createSeller(@Valid @RequestBody CreateSellerRequest req) {
        return service.createSeller(req);
    }

    @GetMapping("/sellers")
    public List<SellerResponse> listSellers() {
        return service.listSellers();
    }

    @PostMapping("/orders")
    public ResponseEntity<OrderResponse> createOrder(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateOrderRequest req) {
        var res = service.createOrder(req, idempotencyKey);
        return ResponseEntity.status(res.replayed() ? HttpStatus.OK : HttpStatus.CREATED).body(res.body());
    }

    @GetMapping("/orders")
    public PagedResponse<OrderResponse> listOrders(
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return service.listOrders(status, page, size);
    }

    @PostMapping("/orders/{orderCode}/refunds")
    public ResponseEntity<RefundResponse> createRefund(
            @PathVariable String orderCode,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateRefundRequest req) {
        var res = service.createRefund(orderCode, req, idempotencyKey);
        return ResponseEntity.status(res.replayed() ? HttpStatus.OK : HttpStatus.CREATED).body(res.body());
    }

    @PostMapping("/settlements/batches")
    public ResponseEntity<SettlementBatchResponse> runSettlementBatch(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateSettlementBatchRequest req) {
        var res = service.runSettlementBatch(req, idempotencyKey);
        return ResponseEntity.status(res.replayed() ? HttpStatus.OK : HttpStatus.CREATED).body(res.body());
    }

    @GetMapping("/settlements/batches")
    public PagedResponse<SettlementBatchResponse> listBatches(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return service.listBatches(page, size);
    }

    @GetMapping("/ledger")
    public PagedResponse<LedgerEntryResponse> listLedger(
            @RequestParam(required = false) String accountCode,
            @RequestParam(required = false) String transactionRef,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return service.listLedger(accountCode, transactionRef, page, size);
    }

    @GetMapping("/outbox")
    public List<OutboxEventResponse> listOutbox() {
        return service.listOutboxEvents();
    }

    @PostMapping("/outbox/relay")
    public Map<String, Integer> triggerRelay() {
        return Map.of("publishedCount", outboxRelay.relayOnce());
    }

    @PostMapping("/outbox/requeue-dead-letters")
    public Map<String, Integer> requeueDeadLetters() {
        return Map.of("requeuedCount", outboxRelay.requeueDeadLetters());
    }

    @GetMapping("/dashboard/summary")
    public DashboardSummaryResponse summary() {
        return service.getDashboardSummary();
    }
}
