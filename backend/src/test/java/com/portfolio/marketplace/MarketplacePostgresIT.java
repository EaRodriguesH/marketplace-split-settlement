package com.portfolio.marketplace;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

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

    @Test
    void verifiesNullableFiltersAndSplitPersistenceInRealPostgres() throws Exception {
        String sfx = UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        String seller = "PGSEL-" + sfx;

        mockMvc.perform(post("/api/v1/sellers")
                        .header("X-API-Key", API_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sellerCode":"%s","name":"PG Seller","commissionBps":1200}
                                """.formatted(seller)))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/v1/orders")
                        .header("X-API-Key", API_KEY)
                        .header("Idempotency-Key", "pg-ord-" + sfx)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"buyerId":"PG-BUYER","currency":"USD","items":[
                                  {"sellerCode":"%s","description":"Item PG","grossAmountCents":10000}
                                ]}
                                """.formatted(seller)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.totalPlatformFeeCents").value(1200))
                .andExpect(jsonPath("$.totalSellerNetCents").value(8800));

        // Exercise nullable filters against PostgreSQL 16
        mockMvc.perform(get("/api/v1/orders").header("X-API-Key", API_KEY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isArray());

        mockMvc.perform(get("/api/v1/ledger").header("X-API-Key", API_KEY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isArray());

        mockMvc.perform(get("/api/v1/dashboard/summary").header("X-API-Key", API_KEY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalSellers").value(org.hamcrest.Matchers.greaterThanOrEqualTo(1)));
    }
}
