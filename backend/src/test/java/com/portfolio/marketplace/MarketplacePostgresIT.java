package com.portfolio.marketplace;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.portfolio.marketplace.domain.LedgerEntryEntity;
import com.portfolio.marketplace.domain.SellerEntity;
import com.portfolio.marketplace.repository.LedgerEntryRepository;
import com.portfolio.marketplace.repository.SellerRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Integration test executed against a real PostgreSQL 16 instance (without Testcontainers).
 */
@SpringBootTest(properties = {
        "app.security.api-key=pg-it-marketplace-key-12345678",
        "app.outbox.relay-enabled=false"
})
@AutoConfigureMockMvc
class MarketplacePostgresIT {

    private static final String API_KEY = "pg-it-marketplace-key-12345678";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private SellerRepository sellerRepository;

    @Autowired
    private LedgerEntryRepository ledgerRepository;

    @Test
    void verifiesConcurrentOrdersMatchLedgerAndParallelIdempotentReplaysInRealPostgres() throws Exception {
        String sfx = UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        String seller = "PGSEL-" + sfx;

        mockMvc.perform(post("/api/v1/sellers")
                        .header("X-API-Key", API_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sellerCode":"%s","name":"PG Seller","commissionBps":1000}
                                """.formatted(seller)))
                .andExpect(status().isCreated());

        // C1 regression: 20 concurrent orders of 10,000 cents (9,000 net each) -> balance MUST equal 180,000 and match ledger
        int orderThreads = 20;
        ExecutorService pool = Executors.newFixedThreadPool(orderThreads);
        CountDownLatch ready = new CountDownLatch(orderThreads);
        CountDownLatch fire = new CountDownLatch(1);
        List<Future<String>> orderFutures = new ArrayList<>();

        for (int i = 0; i < orderThreads; i++) {
            final int idx = i;
            orderFutures.add(pool.submit(() -> {
                ready.countDown();
                fire.await(5, TimeUnit.SECONDS);
                MvcResult res = mockMvc.perform(post("/api/v1/orders")
                                .header("X-API-Key", API_KEY)
                                .header("Idempotency-Key", "pg-conc-" + sfx + "-" + idx)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"buyerId":"PG-BUYER-%d","currency":"USD","items":[
                                          {"sellerCode":"%s","description":"Item %d","grossAmountCents":10000}
                                        ]}
                                        """.formatted(idx, seller, idx)))
                        .andExpect(status().isCreated())
                        .andReturn();
                return res.getResponse().getContentAsString();
            }));
        }
        assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
        fire.countDown();
        String firstOrderBody = null;
        for (Future<String> f : orderFutures) {
            String body = f.get(20, TimeUnit.SECONDS);
            if (firstOrderBody == null) firstOrderBody = body;
        }

        SellerEntity persistedSeller = sellerRepository.findBySellerCodeIgnoreCase(seller).orElseThrow();
        long ledgerCredits = ledgerRepository.search("SELLER_PAYABLE:" + seller, null,
                        org.springframework.data.domain.PageRequest.of(0, 100)).getContent().stream()
                .filter(e -> "CREDIT".equals(e.getEntryType()))
                .mapToLong(LedgerEntryEntity::getAmountCents).sum();
        assertThat(persistedSeller.getAvailableBalanceCents()).isEqualTo(180_000L);
        assertThat(ledgerCredits).isEqualTo(180_000L);

        // M4 regression: 6 parallel refund requests with the SAME Idempotency-Key -> 1x201 + 5x200 (zero 422)
        JsonNode firstOrder = objectMapper.readTree(firstOrderBody);
        String orderCode = firstOrder.get("orderCode").asText();
        long itemId = firstOrder.get("items").get(0).get("itemId").asLong();

        int replayThreads = 6;
        CountDownLatch refReady = new CountDownLatch(replayThreads);
        CountDownLatch refFire = new CountDownLatch(1);
        AtomicInteger refCreated = new AtomicInteger();
        AtomicInteger refReplayed = new AtomicInteger();
        List<Future<?>> refFutures = new ArrayList<>();
        for (int i = 0; i < replayThreads; i++) {
            refFutures.add(pool.submit(() -> {
                refReady.countDown();
                try {
                    refFire.await(5, TimeUnit.SECONDS);
                    int st = mockMvc.perform(post("/api/v1/orders/" + orderCode + "/refunds")
                                    .header("X-API-Key", API_KEY)
                                    .header("Idempotency-Key", "pg-ref-same-" + sfx)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("""
                                            {"orderItemId":%d,"refundAmountCents":10000,"reason":"Full refund"}
                                            """.formatted(itemId)))
                            .andReturn().getResponse().getStatus();
                    if (st == 201) refCreated.incrementAndGet();
                    else if (st == 200) refReplayed.incrementAndGet();
                    else throw new AssertionError("Unexpected refund status: " + st);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }));
        }
        assertThat(refReady.await(5, TimeUnit.SECONDS)).isTrue();
        refFire.countDown();
        for (Future<?> f : refFutures) f.get(20, TimeUnit.SECONDS);
        assertThat(refCreated.get()).isEqualTo(1);
        assertThat(refReplayed.get()).isEqualTo(replayThreads - 1);

        // M4 regression: 6 parallel settlement batch requests with the SAME Idempotency-Key -> 1x201 + 5x200 (zero 422)
        CountDownLatch batchReady = new CountDownLatch(replayThreads);
        CountDownLatch batchFire = new CountDownLatch(1);
        AtomicInteger batchCreated = new AtomicInteger();
        AtomicInteger batchReplayed = new AtomicInteger();
        List<Future<?>> batchFutures = new ArrayList<>();
        for (int i = 0; i < replayThreads; i++) {
            batchFutures.add(pool.submit(() -> {
                batchReady.countDown();
                try {
                    batchFire.await(5, TimeUnit.SECONDS);
                    int st = mockMvc.perform(post("/api/v1/settlements/batches")
                                    .header("X-API-Key", API_KEY)
                                    .header("Idempotency-Key", "pg-batch-same-" + sfx)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("""
                                            {"currency":"USD"}
                                            """))
                            .andReturn().getResponse().getStatus();
                    if (st == 201) batchCreated.incrementAndGet();
                    else if (st == 200) batchReplayed.incrementAndGet();
                    else throw new AssertionError("Unexpected batch status: " + st);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }));
        }
        assertThat(batchReady.await(5, TimeUnit.SECONDS)).isTrue();
        batchFire.countDown();
        for (Future<?> f : batchFutures) f.get(20, TimeUnit.SECONDS);
        pool.shutdownNow();

        assertThat(batchCreated.get()).isEqualTo(1);
        assertThat(batchReplayed.get()).isEqualTo(replayThreads - 1);

        // Exercise nullable filters against PostgreSQL 16
        mockMvc.perform(get("/api/v1/orders").header("X-API-Key", API_KEY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isArray());
        mockMvc.perform(get("/api/v1/ledger").header("X-API-Key", API_KEY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isArray());
    }
}
