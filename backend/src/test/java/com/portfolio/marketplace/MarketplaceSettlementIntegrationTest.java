package com.portfolio.marketplace;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.portfolio.marketplace.domain.LedgerEntryEntity;
import com.portfolio.marketplace.repository.LedgerEntryRepository;
import com.portfolio.marketplace.service.OutboxRelayService;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.net.URI;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}"
})
@EmbeddedKafka(partitions = 1, topics = {"marketplace.settlement.events"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class MarketplaceSettlementIntegrationTest {

    private static final String API_KEY = "test-marketplace-api-key-12345678";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private LedgerEntryRepository ledgerRepository;

    @Autowired
    private OutboxRelayService outboxRelay;

    @Autowired
    private EmbeddedKafkaBroker embeddedKafka;

    @Test
    void enforcesAuthIncludingEncodedPaths() throws Exception {
        mockMvc.perform(get("/api/v1/sellers")).andExpect(status().isUnauthorized());
        mockMvc.perform(get(URI.create("/%61pi/v1/sellers"))).andExpect(status().isUnauthorized());
        mockMvc.perform(get(URI.create("/api;x=1/v1/sellers"))).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }

    @Test
    void fullSplitLedgerPartialRefundConcurrencySettlementBatchAndKafkaOutbox() throws Exception {
        String sfx = UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        String sellerA = "SEL-A-" + sfx;
        String sellerB = "SEL-B-" + sfx;

        mockMvc.perform(post("/api/v1/sellers")
                        .header("X-API-Key", API_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sellerCode":"%s","name":"Alpha Store","commissionBps":1000}
                                """.formatted(sellerA)))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/v1/sellers")
                        .header("X-API-Key", API_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sellerCode":"%s","name":"Beta Gear","commissionBps":1500}
                                """.formatted(sellerB)))
                .andExpect(status().isCreated());

        // Create multi-seller order: $100.00 (10% fee -> 1000 fee, 9000 net) + $200.00 (15% fee -> 3000 fee, 17000 net)
        String orderIdem = "ord-idem-" + sfx;
        String orderBody = """
                {"buyerId":"BUYER-1","currency":"USD","items":[
                  {"sellerCode":"%s","description":"Keyboard","grossAmountCents":10000},
                  {"sellerCode":"%s","description":"Monitor","grossAmountCents":20000}
                ]}
                """.formatted(sellerA, sellerB);

        MvcResult ordRes = mockMvc.perform(post("/api/v1/orders")
                        .header("X-API-Key", API_KEY)
                        .header("Idempotency-Key", orderIdem)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(orderBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.totalGrossCents").value(30000))
                .andExpect(jsonPath("$.totalPlatformFeeCents").value(4000))
                .andExpect(jsonPath("$.totalSellerNetCents").value(26000))
                .andReturn();

        JsonNode ordJson = objectMapper.readTree(ordRes.getResponse().getContentAsString());
        String orderCode = ordJson.get("orderCode").asText();
        long itemAId = ordJson.get("items").get(0).get("itemId").asLong();

        // Idempotent replay -> 200
        mockMvc.perform(post("/api/v1/orders")
                        .header("X-API-Key", API_KEY)
                        .header("Idempotency-Key", orderIdem)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(orderBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orderCode").value(orderCode));

        // Conflicting payload on same key -> 409
        mockMvc.perform(post("/api/v1/orders")
                        .header("X-API-Key", API_KEY)
                        .header("Idempotency-Key", orderIdem)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"buyerId":"BUYER-2","currency":"USD","items":[
                                  {"sellerCode":"%s","description":"Other","grossAmountCents":5000}
                                ]}
                                """.formatted(sellerA)))
                .andExpect(status().isConflict());

        // Verify double-entry ledger balance for orderCode
        assertDoubleEntryBalanced(orderCode);

        // Concurrent partial refunds on itemA (gross 10000): 6 threads each requesting 4000 -> at most 2 succeed (8000 <= 10000), 4 fail 422!
        int threads = 6;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch fire = new CountDownLatch(1);
        AtomicInteger refundedOk = new AtomicInteger();
        AtomicInteger rejectedOver = new AtomicInteger();

        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            final int idx = i;
            futures.add(pool.submit(() -> {
                ready.countDown();
                try {
                    fire.await(5, TimeUnit.SECONDS);
                    int st = mockMvc.perform(post("/api/v1/orders/" + orderCode + "/refunds")
                                    .header("X-API-Key", API_KEY)
                                    .header("Idempotency-Key", "ref-" + sfx + "-" + idx)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("""
                                            {"orderItemId":%d,"refundAmountCents":4000,"reason":"Partial refund %d"}
                                            """.formatted(itemAId, idx)))
                            .andReturn().getResponse().getStatus();
                    if (st == 201) refundedOk.incrementAndGet();
                    else if (st == 422) rejectedOver.incrementAndGet();
                    else throw new AssertionError("Unexpected status: " + st);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }));
        }
        assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
        fire.countDown();
        for (Future<?> f : futures) {
            f.get(15, TimeUnit.SECONDS);
        }
        pool.shutdownNow();

        assertThat(refundedOk.get()).isEqualTo(2);
        assertThat(rejectedOver.get()).isEqualTo(4);

        // Run settlement batch: Seller A has 9000 - (2 * 3600) = 1800; Seller B has 17000 -> total payout 18800
        MvcResult batchRes = mockMvc.perform(post("/api/v1/settlements/batches")
                        .header("X-API-Key", API_KEY)
                        .header("Idempotency-Key", "batch-" + sfx)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"currency":"USD"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.totalPayoutCents").value(18800))
                .andExpect(jsonPath("$.sellerCount").value(2))
                .andReturn();

        String batchCode = objectMapper.readTree(batchRes.getResponse().getContentAsString()).get("batchCode").asText();
        assertDoubleEntryBalanced(batchCode);

        // Relay outbox via scheduledRelay path (testing TransactionTemplate, no @Transactional self-invocation bug)
        int published = outboxRelay.relayOnce();
        assertThat(published).isGreaterThanOrEqualTo(4); // 1 order + 2 refunds + 1 batch

        // Validation regressions: missing commissionBps -> 400; items:[null] -> 400
        mockMvc.perform(post("/api/v1/sellers")
                        .header("X-API-Key", API_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sellerCode":"NO-BPS","name":"Missing BPS"}
                                """))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/v1/orders")
                        .header("X-API-Key", API_KEY)
                        .header("Idempotency-Key", "null-item-" + sfx)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"buyerId":"B1","currency":"USD","items":[null]}
                                """))
                .andExpect(status().isBadRequest());

        // Requeue dead-letters endpoint works cleanly
        mockMvc.perform(post("/api/v1/outbox/requeue-dead-letters")
                        .header("X-API-Key", API_KEY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.requeuedCount").value(0));

        Map<String, Object> consumerProps = Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, embeddedKafka.getBrokersAsString(),
                ConsumerConfig.GROUP_ID_CONFIG, "verify-" + sfx,
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class
        );
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(consumerProps)) {
            consumer.subscribe(List.of("marketplace.settlement.events"));
            int received = 0;
            long deadline = System.currentTimeMillis() + 10_000;
            while (received < 4 && System.currentTimeMillis() < deadline) {
                ConsumerRecords<String, String> records = consumer.poll(Duration.ofMillis(300));
                received += records.count();
            }
            assertThat(received).isGreaterThanOrEqualTo(4);
        }
    }

    private void assertDoubleEntryBalanced(String txRef) {
        List<LedgerEntryEntity> entries = ledgerRepository.findByTransactionRefOrderByIdAsc(txRef);
        assertThat(entries).isNotEmpty();
        long debits = entries.stream().filter(e -> "DEBIT".equals(e.getEntryType())).mapToLong(LedgerEntryEntity::getAmountCents).sum();
        long credits = entries.stream().filter(e -> "CREDIT".equals(e.getEntryType())).mapToLong(LedgerEntryEntity::getAmountCents).sum();
        assertThat(debits).isGreaterThan(0);
        assertThat(debits).isEqualTo(credits);
    }
}
