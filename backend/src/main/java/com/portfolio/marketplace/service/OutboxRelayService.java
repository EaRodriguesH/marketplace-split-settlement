package com.portfolio.marketplace.service;

import com.portfolio.marketplace.config.AppConfig;
import com.portfolio.marketplace.domain.OutboxEventEntity;
import com.portfolio.marketplace.repository.OutboxEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.util.List;
import java.util.concurrent.TimeUnit;

@Service
public class OutboxRelayService {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelayService.class);

    private final OutboxEventRepository outboxRepository;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final AppConfig.OutboxProperties properties;
    private final TransactionTemplate txTemplate;
    private final Clock clock;

    public OutboxRelayService(OutboxEventRepository outboxRepository,
                              KafkaTemplate<String, String> kafkaTemplate,
                              AppConfig.OutboxProperties properties,
                              TransactionTemplate txTemplate,
                              Clock clock) {
        this.outboxRepository = outboxRepository;
        this.kafkaTemplate = kafkaTemplate;
        this.properties = properties;
        this.txTemplate = txTemplate;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${app.outbox.poll-interval-ms:2000}")
    public void scheduledRelay() {
        if (properties.relayEnabled()) {
            relayOnce();
        }
    }

    public int relayOnce() {
        Integer published = txTemplate.execute(status -> {
            List<OutboxEventEntity> pending = outboxRepository.findPendingForUpdate(PageRequest.of(0, 25));
            int publishedCount = 0;
            for (OutboxEventEntity event : pending) {
                try {
                    kafkaTemplate.send(properties.topic(), event.getAggregateId(), event.getPayloadJson())
                            .get(5, TimeUnit.SECONDS);
                    event.markPublished(clock.instant());
                    publishedCount++;
                } catch (Exception ex) {
                    log.warn("Failed publishing outbox event {}: {}", event.getEventId(), ex.getMessage());
                    event.markFailed(ex.getMessage(), properties.maxAttempts());
                }
                outboxRepository.save(event);
            }
            return publishedCount;
        });
        return published != null ? published : 0;
    }

    public int requeueDeadLetters() {
        Integer count = txTemplate.execute(status -> {
            List<OutboxEventEntity> dead = outboxRepository.findDeadLettersForUpdate();
            for (OutboxEventEntity e : dead) {
                e.requeue();
            }
            outboxRepository.saveAll(dead);
            return dead.size();
        });
        return count != null ? count : 0;
    }
}
