package com.portfolio.marketplace.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.portfolio.marketplace.domain.*;
import com.portfolio.marketplace.repository.*;
import com.portfolio.marketplace.web.dto.MarketplaceDtos.*;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.*;

@Service
public class MarketplaceSettlementService {

    private final SellerRepository sellerRepository;
    private final MarketplaceOrderRepository orderRepository;
    private final OrderSplitItemRepository splitItemRepository;
    private final OrderRefundRepository refundRepository;
    private final SettlementBatchRepository batchRepository;
    private final SettlementPayoutRepository payoutRepository;
    private final LedgerEntryRepository ledgerRepository;
    private final OutboxEventRepository outboxRepository;
    private final TransactionTemplate txTemplate;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public MarketplaceSettlementService(SellerRepository sellerRepository,
                                        MarketplaceOrderRepository orderRepository,
                                        OrderSplitItemRepository splitItemRepository,
                                        OrderRefundRepository refundRepository,
                                        SettlementBatchRepository batchRepository,
                                        SettlementPayoutRepository payoutRepository,
                                        LedgerEntryRepository ledgerRepository,
                                        OutboxEventRepository outboxRepository,
                                        TransactionTemplate txTemplate,
                                        ObjectMapper objectMapper,
                                        Clock clock) {
        this.sellerRepository = sellerRepository;
        this.orderRepository = orderRepository;
        this.splitItemRepository = splitItemRepository;
        this.refundRepository = refundRepository;
        this.batchRepository = batchRepository;
        this.payoutRepository = payoutRepository;
        this.ledgerRepository = ledgerRepository;
        this.outboxRepository = outboxRepository;
        this.txTemplate = txTemplate;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    public record IdempotentResult<T>(T body, boolean replayed) {}

    @Transactional
    public SellerResponse createSeller(CreateSellerRequest req) {
        String code = req.sellerCode().trim().toUpperCase(Locale.ROOT);
        if (sellerRepository.findBySellerCodeIgnoreCase(code).isPresent()) {
            throw new ApiException(HttpStatus.CONFLICT, "Duplicate Seller", "Seller code already exists: " + code);
        }
        SellerEntity saved = sellerRepository.saveAndFlush(
                new SellerEntity(code, req.name().trim(), req.commissionBps(), clock.instant())
        );
        return toSellerResponse(saved);
    }

    @Transactional(readOnly = true)
    public List<SellerResponse> listSellers() {
        return sellerRepository.findAll().stream()
                .sorted(Comparator.comparing(SellerEntity::getId))
                .map(MarketplaceSettlementService::toSellerResponse)
                .toList();
    }

    public IdempotentResult<OrderResponse> createOrder(CreateOrderRequest req, String idempotencyKey) {
        String cleanKey = requireIdempotencyKey(idempotencyKey);
        String reqHash = canonicalHash(req);

        try {
            return txTemplate.execute(status -> {
                Optional<MarketplaceOrderEntity> existing = orderRepository.findByIdempotencyKey(cleanKey);
                if (existing.isPresent()) {
                    return handleExistingOrderReplay(existing.get(), reqHash);
                }

                // Resolve only seller IDs before locking so Hibernate L1 cache never returns stale balances
                Map<String, Long> sellerIdsByCode = new LinkedHashMap<>();
                for (OrderItemInput item : req.items()) {
                    String code = item.sellerCode().trim().toUpperCase(Locale.ROOT);
                    if (!sellerIdsByCode.containsKey(code)) {
                        Long id = sellerRepository.findIdBySellerCodeIgnoreCase(code)
                                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Seller Not Found", "Unknown seller: " + code));
                        sellerIdsByCode.put(code, id);
                    }
                }
                List<SellerEntity> lockedSellers = sellerRepository.findAllByIdInForUpdateOrdered(sellerIdsByCode.values());
                // Re-check idempotency after acquiring locks for concurrent identical requests
                Optional<MarketplaceOrderEntity> existingAfterLock = orderRepository.findByIdempotencyKey(cleanKey);
                if (existingAfterLock.isPresent()) {
                    return handleExistingOrderReplay(existingAfterLock.get(), reqHash);
                }
                Map<String, SellerEntity> sellersByCode = new HashMap<>();
                for (SellerEntity s : lockedSellers) {
                    if (!s.isActive()) {
                        throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "Seller Inactive", "Seller is inactive: " + s.getSellerCode());
                    }
                    sellersByCode.put(s.getSellerCode(), s);
                }

                long totalGross = 0L;
                long totalFee = 0L;
                long totalNet = 0L;
                record ComputedItem(SellerEntity seller, String desc, long gross, long fee, long net) {}
                List<ComputedItem> computed = new ArrayList<>();
                for (OrderItemInput item : req.items()) {
                    String code = item.sellerCode().trim().toUpperCase(Locale.ROOT);
                    SellerEntity seller = sellersByCode.get(code);
                    SplitCalculator.SplitAmounts split = SplitCalculator.calculateSplit(item.grossAmountCents(), seller.getCommissionBps());
                    totalGross = Math.addExact(totalGross, item.grossAmountCents());
                    totalFee = Math.addExact(totalFee, split.platformFeeCents());
                    totalNet = Math.addExact(totalNet, split.sellerNetCents());
                    computed.add(new ComputedItem(seller, item.description().trim(), item.grossAmountCents(), split.platformFeeCents(), split.sellerNetCents()));
                }

                Instant now = clock.instant();
                String orderCode = "ORD-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
                MarketplaceOrderEntity order = orderRepository.saveAndFlush(new MarketplaceOrderEntity(
                        orderCode, cleanKey, reqHash, req.buyerId().trim(), req.currency(),
                        totalGross, totalFee, totalNet, now
                ));

                // Double-entry ledger: DEBIT BUYER_CLEARING == CREDIT PLATFORM_REVENUE + sum(CREDIT SELLER_PAYABLE)
                ledgerRepository.save(new LedgerEntryEntity(
                        orderCode, "BUYER_CLEARING", "DEBIT", totalGross, req.currency(),
                        "Buyer payment captured for " + orderCode, now
                ));
                if (totalFee > 0) {
                    ledgerRepository.save(new LedgerEntryEntity(
                            orderCode, "PLATFORM_REVENUE", "CREDIT", totalFee, req.currency(),
                            "Platform commission for " + orderCode, now
                    ));
                }

                Map<String, Long> netPerSeller = new LinkedHashMap<>();
                List<OrderSplitItemEntity> savedItems = new ArrayList<>();
                for (ComputedItem ci : computed) {
                    savedItems.add(splitItemRepository.save(new OrderSplitItemEntity(
                            order.getId(), ci.seller().getId(), ci.seller().getSellerCode(),
                            ci.desc(), ci.seller().getCommissionBps(), ci.gross(), ci.fee(), ci.net()
                    )));
                    ci.seller().credit(ci.net(), now);
                    netPerSeller.merge(ci.seller().getSellerCode(), ci.net(), Math::addExact);
                }
                sellerRepository.saveAll(lockedSellers);

                for (var entry : netPerSeller.entrySet()) {
                    if (entry.getValue() > 0) {
                        ledgerRepository.save(new LedgerEntryEntity(
                                orderCode, "SELLER_PAYABLE:" + entry.getKey(), "CREDIT", entry.getValue(), req.currency(),
                                "Seller split net payable for " + orderCode, now
                        ));
                    }
                }

                // Transactional outbox event
                outboxRepository.save(new OutboxEventEntity(
                        "EVT-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT),
                        "ORDER", orderCode, "ORDER_SPLIT_RECORDED",
                        toJson(Map.of(
                                "eventType", "ORDER_SPLIT_RECORDED",
                                "orderCode", orderCode,
                                "currency", req.currency(),
                                "totalGrossCents", totalGross,
                                "totalPlatformFeeCents", totalFee,
                                "totalSellerNetCents", totalNet
                        )),
                        now
                ));

                return new IdempotentResult<>(toOrderResponse(order, savedItems), false);
            });
        } catch (DataIntegrityViolationException ex) {
            return txTemplate.execute(st -> orderRepository.findByIdempotencyKey(cleanKey)
                    .map(o -> handleExistingOrderReplay(o, reqHash))
                    .orElseThrow(() -> ex));
        }
    }

    private record RefundHashPayload(String orderCode, CreateRefundRequest request) {}

    public IdempotentResult<RefundResponse> createRefund(String orderCode, CreateRefundRequest req, String idempotencyKey) {
        String cleanKey = requireIdempotencyKey(idempotencyKey);
        String reqHash = canonicalHash(new RefundHashPayload(orderCode.trim(), req));

        try {
            return txTemplate.execute(status -> {
                Optional<OrderRefundEntity> existing = refundRepository.findByIdempotencyKey(cleanKey);
                if (existing.isPresent()) {
                    return handleExistingRefundReplay(existing.get(), orderCode, reqHash);
                }

                MarketplaceOrderEntity order = orderRepository.findByOrderCodeForUpdate(orderCode.trim())
                        .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Order Not Found", "Unknown order: " + orderCode));

                // Re-check idempotency after acquiring pessimistic lock so concurrent retries replay cleanly
                Optional<OrderRefundEntity> existingAfterLock = refundRepository.findByIdempotencyKey(cleanKey);
                if (existingAfterLock.isPresent()) {
                    return handleExistingRefundReplay(existingAfterLock.get(), order.getOrderCode(), reqHash);
                }

                List<OrderSplitItemEntity> items = splitItemRepository.findByOrderIdOrderByIdAsc(order.getId());
                OrderSplitItemEntity target = items.stream()
                        .filter(i -> i.getId().equals(req.orderItemId()))
                        .findFirst()
                        .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Order Item Not Found",
                                "Item " + req.orderItemId() + " does not belong to order " + order.getOrderCode()));

                if (req.refundAmountCents() > target.remainingGrossCents()) {
                    throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "Refund Exceeds Remaining Balance",
                            "Requested refund " + req.refundAmountCents() + " exceeds remaining " + target.remainingGrossCents() + " cents");
                }

                SellerEntity seller = sellerRepository.findAllByIdInForUpdateOrdered(List.of(target.getSellerId()))
                        .stream().findFirst().orElseThrow();

                SplitCalculator.SplitAmounts splitRefund = SplitCalculator.calculateProportionalRefund(
                        req.refundAmountCents(),
                        target.remainingGrossCents(),
                        target.remainingPlatformFeeCents(),
                        target.remainingSellerNetCents()
                );

                Instant now = clock.instant();
                String refundCode = "REF-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);

                target.applyRefund(req.refundAmountCents(), splitRefund.platformFeeCents(), splitRefund.sellerNetCents());
                splitItemRepository.save(target);

                order.recordRefund(req.refundAmountCents(), now);
                orderRepository.save(order);

                seller.debit(splitRefund.sellerNetCents(), now);
                sellerRepository.save(seller);

                OrderRefundEntity refund = refundRepository.saveAndFlush(new OrderRefundEntity(
                        refundCode, cleanKey, reqHash, order.getId(), target.getId(),
                        seller.getSellerCode(), req.refundAmountCents(),
                        splitRefund.platformFeeCents(), splitRefund.sellerNetCents(),
                        req.reason().trim(), now
                ));

                // Reversing double-entry ledger
                if (splitRefund.platformFeeCents() > 0) {
                    ledgerRepository.save(new LedgerEntryEntity(
                            refundCode, "PLATFORM_REVENUE", "DEBIT", splitRefund.platformFeeCents(), order.getCurrency(),
                            "Proportional platform fee refund for " + order.getOrderCode(), now
                    ));
                }
                if (splitRefund.sellerNetCents() > 0) {
                    ledgerRepository.save(new LedgerEntryEntity(
                            refundCode, "SELLER_PAYABLE:" + seller.getSellerCode(), "DEBIT", splitRefund.sellerNetCents(), order.getCurrency(),
                            "Proportional seller net refund for " + order.getOrderCode(), now
                    ));
                }
                ledgerRepository.save(new LedgerEntryEntity(
                        refundCode, "BUYER_CLEARING", "CREDIT", req.refundAmountCents(), order.getCurrency(),
                        "Buyer partial refund " + refundCode + " for " + order.getOrderCode(), now
                ));

                outboxRepository.save(new OutboxEventEntity(
                        "EVT-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT),
                        "REFUND", refundCode, "ORDER_PARTIALLY_REFUNDED",
                        toJson(Map.of(
                                "eventType", "ORDER_PARTIALLY_REFUNDED",
                                "refundCode", refundCode,
                                "orderCode", order.getOrderCode(),
                                "sellerCode", seller.getSellerCode(),
                                "refundGrossCents", req.refundAmountCents(),
                                "refundPlatformFeeCents", splitRefund.platformFeeCents(),
                                "refundSellerNetCents", splitRefund.sellerNetCents()
                        )),
                        now
                ));

                return new IdempotentResult<>(toRefundResponse(refund, order.getOrderCode()), false);
            });
        } catch (DataIntegrityViolationException ex) {
            return txTemplate.execute(st -> refundRepository.findByIdempotencyKey(cleanKey)
                    .map(r -> handleExistingRefundReplay(r, orderCode, reqHash))
                    .orElseThrow(() -> ex));
        }
    }

    public IdempotentResult<SettlementBatchResponse> runSettlementBatch(CreateSettlementBatchRequest req, String idempotencyKey) {
        String cleanKey = requireIdempotencyKey(idempotencyKey);
        String reqHash = canonicalHash(req);

        try {
            return txTemplate.execute(status -> {
                Optional<SettlementBatchEntity> existing = batchRepository.findByIdempotencyKey(cleanKey);
                if (existing.isPresent()) {
                    return handleExistingBatchReplay(existing.get(), reqHash);
                }

                List<SellerEntity> eligible = sellerRepository.findEligibleForSettlementForUpdate();
                // Re-check idempotency after acquiring locks so concurrent identical batch requests replay 200
                Optional<SettlementBatchEntity> existingAfterLock = batchRepository.findByIdempotencyKey(cleanKey);
                if (existingAfterLock.isPresent()) {
                    return handleExistingBatchReplay(existingAfterLock.get(), reqHash);
                }
                if (eligible.isEmpty()) {
                    throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "Nothing To Settle",
                            "No active sellers currently have a positive available balance");
                }

                Instant now = clock.instant();
                String batchCode = "SET-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
                long totalPayout = 0L;
                for (SellerEntity s : eligible) {
                    totalPayout = Math.addExact(totalPayout, s.getAvailableBalanceCents());
                }

                SettlementBatchEntity batch = batchRepository.saveAndFlush(new SettlementBatchEntity(
                        batchCode, cleanKey, reqHash, req.currency(), totalPayout, eligible.size(), now
                ));

                List<SettlementPayoutEntity> payouts = new ArrayList<>();
                for (SellerEntity s : eligible) {
                    long payoutCents = s.getAvailableBalanceCents();
                    s.settle(payoutCents, now);
                    payouts.add(payoutRepository.save(new SettlementPayoutEntity(
                            batch.getId(), s.getId(), s.getSellerCode(), payoutCents, now
                    )));
                    ledgerRepository.save(new LedgerEntryEntity(
                            batchCode, "SELLER_PAYABLE:" + s.getSellerCode(), "DEBIT", payoutCents, req.currency(),
                            "Settlement payout in batch " + batchCode, now
                    ));
                }
                sellerRepository.saveAll(eligible);

                ledgerRepository.save(new LedgerEntryEntity(
                        batchCode, "BANK_SETTLEMENT_OUTBOUND", "CREDIT", totalPayout, req.currency(),
                        "Batch settlement outbound transfer " + batchCode, now
                ));

                outboxRepository.save(new OutboxEventEntity(
                        "EVT-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT),
                        "SETTLEMENT_BATCH", batchCode, "SETTLEMENT_BATCH_DISPATCHED",
                        toJson(Map.of(
                                "eventType", "SETTLEMENT_BATCH_DISPATCHED",
                                "batchCode", batchCode,
                                "currency", req.currency(),
                                "totalPayoutCents", totalPayout,
                                "sellerCount", eligible.size()
                        )),
                        now
                ));

                return new IdempotentResult<>(toBatchResponse(batch, payouts), false);
            });
        } catch (DataIntegrityViolationException ex) {
            return txTemplate.execute(st -> batchRepository.findByIdempotencyKey(cleanKey)
                    .map(b -> handleExistingBatchReplay(b, reqHash))
                    .orElseThrow(() -> ex));
        }
    }

    @Transactional(readOnly = true)
    public PagedResponse<OrderResponse> listOrders(String status, int page, int size) {
        validatePage(page, size);
        String cleanStatus = (status == null || status.isBlank()) ? null : status.trim().toUpperCase(Locale.ROOT);
        Page<MarketplaceOrderEntity> result = orderRepository.search(cleanStatus, PageRequest.of(page, size));
        List<OrderResponse> items = result.getContent().stream()
                .map(o -> toOrderResponse(o, splitItemRepository.findByOrderIdOrderByIdAsc(o.getId())))
                .toList();
        return new PagedResponse<>(items, page, size, result.getTotalElements(), result.getTotalPages());
    }

    @Transactional(readOnly = true)
    public PagedResponse<SettlementBatchResponse> listBatches(int page, int size) {
        validatePage(page, size);
        Page<SettlementBatchEntity> result = batchRepository.findAllByOrderByCreatedAtDescIdDesc(PageRequest.of(page, size));
        List<SettlementBatchResponse> items = result.getContent().stream()
                .map(b -> toBatchResponse(b, payoutRepository.findByBatchIdOrderByIdAsc(b.getId())))
                .toList();
        return new PagedResponse<>(items, page, size, result.getTotalElements(), result.getTotalPages());
    }

    @Transactional(readOnly = true)
    public PagedResponse<LedgerEntryResponse> listLedger(String accountCode, String transactionRef, int page, int size) {
        validatePage(page, size);
        String cleanAccount = (accountCode == null || accountCode.isBlank()) ? null : accountCode.trim();
        String cleanTx = (transactionRef == null || transactionRef.isBlank()) ? null : transactionRef.trim();
        Page<LedgerEntryEntity> result = ledgerRepository.search(cleanAccount, cleanTx, PageRequest.of(page, size));
        List<LedgerEntryResponse> items = result.getContent().stream()
                .map(l -> new LedgerEntryResponse(l.getId(), l.getTransactionRef(), l.getAccountCode(),
                        l.getEntryType(), l.getAmountCents(), l.getCurrency(), l.getDescription(), l.getCreatedAt()))
                .toList();
        return new PagedResponse<>(items, page, size, result.getTotalElements(), result.getTotalPages());
    }

    @Transactional(readOnly = true)
    public List<OutboxEventResponse> listOutboxEvents() {
        return outboxRepository.findTop50ByOrderByCreatedAtDescIdDesc().stream()
                .map(e -> new OutboxEventResponse(e.getEventId(), e.getAggregateType(), e.getAggregateId(),
                        e.getEventType(), e.getStatus(), e.getAttempts(), e.getLastError(),
                        e.getCreatedAt(), e.getPublishedAt()))
                .toList();
    }

    @Transactional(readOnly = true)
    public DashboardSummaryResponse getDashboardSummary() {
        List<SellerEntity> sellers = sellerRepository.findAll();
        long available = sellers.stream().mapToLong(SellerEntity::getAvailableBalanceCents).sum();
        long settled = sellers.stream().mapToLong(SellerEntity::getTotalSettledCents).sum();
        List<OutboxEventEntity> outbox = outboxRepository.findAll();
        long pending = outbox.stream().filter(e -> "PENDING".equals(e.getStatus())).count();
        long published = outbox.stream().filter(e -> "PUBLISHED".equals(e.getStatus())).count();
        return new DashboardSummaryResponse(sellers.size(), available, settled, orderRepository.count(), pending, published);
    }

    private IdempotentResult<OrderResponse> handleExistingOrderReplay(MarketplaceOrderEntity existing, String reqHash) {
        if (!existing.getRequestHash().equals(reqHash)) {
            throw new ApiException(HttpStatus.CONFLICT, "Idempotency Conflict",
                    "Idempotency-Key already used with a different order payload");
        }
        return new IdempotentResult<>(
                toOrderResponse(existing, splitItemRepository.findByOrderIdOrderByIdAsc(existing.getId())), true
        );
    }

    private IdempotentResult<RefundResponse> handleExistingRefundReplay(OrderRefundEntity existing, String orderCode, String reqHash) {
        if (!existing.getRequestHash().equals(reqHash)) {
            throw new ApiException(HttpStatus.CONFLICT, "Idempotency Conflict",
                    "Idempotency-Key already used with a different refund payload");
        }
        return new IdempotentResult<>(toRefundResponse(existing, orderCode), true);
    }

    private IdempotentResult<SettlementBatchResponse> handleExistingBatchReplay(SettlementBatchEntity existing, String reqHash) {
        if (!existing.getRequestHash().equals(reqHash)) {
            throw new ApiException(HttpStatus.CONFLICT, "Idempotency Conflict",
                    "Idempotency-Key already used with a different settlement request");
        }
        return new IdempotentResult<>(
                toBatchResponse(existing, payoutRepository.findByBatchIdOrderByIdAsc(existing.getId())), true
        );
    }

    private static String requireIdempotencyKey(String key) {
        if (key == null || key.isBlank() || key.trim().length() > 128) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Idempotency-Key Required",
                    "Header 'Idempotency-Key' is required (1..128 chars)");
        }
        return key.trim();
    }

    private static void validatePage(int page, int size) {
        if (page < 0 || page > 10_000 || size < 1 || size > 100) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Invalid Pagination", "page must be 0..10000 and size 1..100");
        }
    }

    private String canonicalHash(Object value) {
        try {
            String json = objectMapper.writeValueAsString(value);
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(json.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("Failed to hash request", e);
        }
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            return "{}";
        }
    }

    private static SellerResponse toSellerResponse(SellerEntity s) {
        return new SellerResponse(s.getId(), s.getSellerCode(), s.getName(), s.getCommissionBps(),
                s.getAvailableBalanceCents(), s.getTotalSettledCents(), s.isActive(), s.getCreatedAt());
    }

    private static OrderResponse toOrderResponse(MarketplaceOrderEntity o, List<OrderSplitItemEntity> items) {
        List<SplitItemResponse> itemDtos = items.stream()
                .map(i -> new SplitItemResponse(i.getId(), i.getSellerCode(), i.getDescription(), i.getCommissionBps(),
                        i.getGrossAmountCents(), i.getPlatformFeeCents(), i.getSellerNetCents(),
                        i.getRefundedGrossCents(), i.remainingGrossCents()))
                .toList();
        return new OrderResponse(o.getOrderCode(), o.getBuyerId(), o.getCurrency(),
                o.getTotalGrossCents(), o.getTotalPlatformFeeCents(), o.getTotalSellerNetCents(),
                o.getTotalRefundedCents(), o.getStatus(), itemDtos, o.getCreatedAt());
    }

    private static RefundResponse toRefundResponse(OrderRefundEntity r, String orderCode) {
        return new RefundResponse(r.getRefundCode(), orderCode, r.getOrderItemId(), r.getSellerCode(),
                r.getRefundGrossCents(), r.getRefundPlatformFeeCents(), r.getRefundSellerNetCents(),
                r.getReason(), r.getCreatedAt());
    }

    private static SettlementBatchResponse toBatchResponse(SettlementBatchEntity b, List<SettlementPayoutEntity> payouts) {
        List<PayoutItemResponse> items = payouts.stream()
                .map(p -> new PayoutItemResponse(p.getSellerCode(), p.getPayoutAmountCents()))
                .toList();
        return new SettlementBatchResponse(b.getBatchCode(), b.getCurrency(), b.getTotalPayoutCents(),
                b.getSellerCount(), b.getStatus(), items, b.getCreatedAt());
    }
}
