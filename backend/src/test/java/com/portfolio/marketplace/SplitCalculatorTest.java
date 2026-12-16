package com.portfolio.marketplace;

import com.portfolio.marketplace.service.SplitCalculator;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SplitCalculatorTest {

    @Test
    void calculatesExactIntegerSplitAndMultiStepPartialRefundsWithZeroDrift() {
        // $100.01 (10001 cents) at 12.34% (1234 bps) -> fee = 1234, net = 8767
        var split = SplitCalculator.calculateSplit(10_001L, 1_234);
        assertThat(split.platformFeeCents()).isEqualTo(1_234L);
        assertThat(split.sellerNetCents()).isEqualTo(8_767L);
        assertThat(split.platformFeeCents() + split.sellerNetCents()).isEqualTo(10_001L);

        // Refund in 3 partial steps summing to 10001 -> exact fee & net recovered
        long remGross = 10_001L;
        long remFee = split.platformFeeCents();
        long remNet = split.sellerNetCents();
        long sumFee = 0L, sumNet = 0L;

        for (long step : new long[]{3_333L, 3_333L, 3_335L}) {
            var r = SplitCalculator.calculateProportionalRefund(step, remGross, remFee, remNet);
            assertThat(r.platformFeeCents() + r.sellerNetCents()).isEqualTo(step);
            remGross -= step;
            remFee -= r.platformFeeCents();
            remNet -= r.sellerNetCents();
            sumFee += r.platformFeeCents();
            sumNet += r.sellerNetCents();
        }
        assertThat(remGross).isZero();
        assertThat(sumFee).isEqualTo(split.platformFeeCents());
        assertThat(sumNet).isEqualTo(split.sellerNetCents());
    }
}
