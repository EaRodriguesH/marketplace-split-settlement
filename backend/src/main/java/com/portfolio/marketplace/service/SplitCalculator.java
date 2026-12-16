package com.portfolio.marketplace.service;

import java.math.BigInteger;

/**
 * Exact integer-cents arithmetic for marketplace commission splits and proportional partial refunds.
 */
public final class SplitCalculator {

    private static final BigInteger TEN_THOUSAND = BigInteger.valueOf(10_000L);

    private SplitCalculator() {}

    public record SplitAmounts(long platformFeeCents, long sellerNetCents) {}

    public static SplitAmounts calculateSplit(long grossAmountCents, int commissionBps) {
        if (grossAmountCents <= 0) {
            throw new IllegalArgumentException("grossAmountCents must be positive");
        }
        if (commissionBps < 0 || commissionBps > 5_000) {
            throw new IllegalArgumentException("commissionBps must be between 0 and 5000");
        }
        long platformFee = BigInteger.valueOf(grossAmountCents)
                .multiply(BigInteger.valueOf(commissionBps))
                .divide(TEN_THOUSAND)
                .longValueExact();
        long sellerNet = Math.subtractExact(grossAmountCents, platformFee);
        return new SplitAmounts(platformFee, sellerNet);
    }

    /**
     * Calculates proportional platform fee and seller net refund in integer cents.
     * On full refund of the remaining item balance, returns exact remaining fee & net with zero rounding drift.
     */
    public static SplitAmounts calculateProportionalRefund(long refundGrossCents,
                                                           long remainingGrossCents,
                                                           long remainingPlatformFeeCents,
                                                           long remainingSellerNetCents) {
        if (refundGrossCents <= 0 || refundGrossCents > remainingGrossCents) {
            throw new IllegalArgumentException("refundGrossCents exceeds remaining refundable amount");
        }
        if (refundGrossCents == remainingGrossCents) {
            return new SplitAmounts(remainingPlatformFeeCents, remainingSellerNetCents);
        }
        long feeRefund = BigInteger.valueOf(remainingPlatformFeeCents)
                .multiply(BigInteger.valueOf(refundGrossCents))
                .divide(BigInteger.valueOf(remainingGrossCents))
                .longValueExact();
        feeRefund = Math.min(feeRefund, remainingPlatformFeeCents);
        long netRefund = Math.subtractExact(refundGrossCents, feeRefund);
        if (netRefund > remainingSellerNetCents) {
            long excess = netRefund - remainingSellerNetCents;
            netRefund = remainingSellerNetCents;
            feeRefund = Math.addExact(feeRefund, excess);
        }
        return new SplitAmounts(feeRefund, netRefund);
    }
}
