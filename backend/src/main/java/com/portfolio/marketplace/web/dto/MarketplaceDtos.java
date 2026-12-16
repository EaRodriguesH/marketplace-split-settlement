package com.portfolio.marketplace.web.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.time.Instant;
import java.util.List;

public final class MarketplaceDtos {

    private MarketplaceDtos() {}

    public record CreateSellerRequest(
            @NotBlank @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9_-]+$", message = "sellerCode must be alphanumeric with _ or -") String sellerCode,
            @NotBlank @Size(max = 160) String name,
            @NotNull @Min(0) @Max(5000) Integer commissionBps
    ) {}

    public record SellerResponse(
            Long id,
            String sellerCode,
            String name,
            int commissionBps,
            long availableBalanceCents,
            long totalSettledCents,
            boolean active,
            Instant createdAt
    ) {}

    public record OrderItemInput(
            @NotBlank @Size(max = 64) String sellerCode,
            @NotBlank @Size(max = 240) String description,
            @Min(1) @Max(100_000_000L) long grossAmountCents
    ) {}

    public record CreateOrderRequest(
            @NotBlank @Size(max = 64) String buyerId,
            @NotBlank @Pattern(regexp = "^USD$", message = "currency must be USD") String currency,
            @NotEmpty @Size(max = 50) List<@NotNull @Valid OrderItemInput> items
    ) {}

    public record SplitItemResponse(
            Long itemId,
            String sellerCode,
            String description,
            int commissionBps,
            long grossAmountCents,
            long platformFeeCents,
            long sellerNetCents,
            long refundedGrossCents,
            long remainingGrossCents
    ) {}

    public record OrderResponse(
            String orderCode,
            String buyerId,
            String currency,
            long totalGrossCents,
            long totalPlatformFeeCents,
            long totalSellerNetCents,
            long totalRefundedCents,
            String status,
            List<SplitItemResponse> items,
            Instant createdAt
    ) {}

    public record CreateRefundRequest(
            @NotNull Long orderItemId,
            @Min(1) @Max(100_000_000L) long refundAmountCents,
            @NotBlank @Size(max = 300) String reason
    ) {}

    public record RefundResponse(
            String refundCode,
            String orderCode,
            Long orderItemId,
            String sellerCode,
            long refundGrossCents,
            long refundPlatformFeeCents,
            long refundSellerNetCents,
            String reason,
            Instant createdAt
    ) {}

    public record CreateSettlementBatchRequest(
            @NotBlank @Pattern(regexp = "^USD$", message = "currency must be USD") String currency
    ) {}

    public record PayoutItemResponse(
            String sellerCode,
            long payoutAmountCents
    ) {}

    public record SettlementBatchResponse(
            String batchCode,
            String currency,
            long totalPayoutCents,
            int sellerCount,
            String status,
            List<PayoutItemResponse> payouts,
            Instant createdAt
    ) {}

    public record LedgerEntryResponse(
            Long id,
            String transactionRef,
            String accountCode,
            String entryType,
            long amountCents,
            String currency,
            String description,
            Instant createdAt
    ) {}

    public record OutboxEventResponse(
            String eventId,
            String aggregateType,
            String aggregateId,
            String eventType,
            String status,
            int attempts,
            String lastError,
            Instant createdAt,
            Instant publishedAt
    ) {}

    public record DashboardSummaryResponse(
            int totalSellers,
            long totalAvailableBalanceCents,
            long totalSettledCents,
            long totalOrders,
            long pendingOutboxEvents,
            long publishedOutboxEvents
    ) {}

    public record PagedResponse<T>(
            List<T> items,
            int page,
            int size,
            long totalElements,
            int totalPages
    ) {}
}
