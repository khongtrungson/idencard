package com.sso.auth.qr;

import com.sso.auth.qr.domain.QrSessionState;
import com.sso.auth.qr.spi.QrChannelService;
import com.sso.core.spi.store.ChallengeStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Manages cross-device QR login sessions and pushes state updates to waiting browsers via SSE.
 */
@Service
public class DefaultQrChannelService implements QrChannelService {

    private static final String QR_PREFIX = "qr:session:";
    private static final String EXCHANGE_PREFIX = "qr:exchange:";

    public record QrSessionRecord(
            String qrId,
            String flowId,
            QrSessionState state,
            String approvedUserId,
            String exchangeToken,
            Instant expiresAt,
            Map<String, Object> deviceInfo
    ) {
    }

    private final ChallengeStore challengeStore;
    private final Duration ttl;
    private final Map<String, List<SseEmitter>> emitters = new ConcurrentHashMap<>();

    public DefaultQrChannelService(
            ChallengeStore challengeStore,
            @Value("${sso.qr.ttl-seconds:120}") long ttlSeconds
    ) {
        this.challengeStore = challengeStore;
        this.ttl = Duration.ofSeconds(ttlSeconds);
    }

    public QrSessionRecord createSession(String flowId, Map<String, Object> deviceInfo) {
        String qrId = UUID.randomUUID().toString();
        QrSessionRecord record = new QrSessionRecord(
                qrId,
                flowId,
                QrSessionState.PENDING,
                null,
                null,
                Instant.now().plus(ttl),
                deviceInfo != null ? deviceInfo : Map.of()
        );
        challengeStore.put(QR_PREFIX + qrId, record, ttl);
        return record;
    }

    public String consumeExchangeToken(String exchangeToken) {
        if (exchangeToken == null) {
            return null;
        }
        return challengeStore.getAndConsume(EXCHANGE_PREFIX + exchangeToken, String.class).orElse(null);
    }

    @Override
    public SseEmitter subscribe(String qrId) {
        SseEmitter emitter = new SseEmitter(ttl.toMillis());
        emitters.computeIfAbsent(qrId, k -> new CopyOnWriteArrayList<>()).add(emitter);
        emitter.onCompletion(() -> removeEmitter(qrId, emitter));
        emitter.onTimeout(() -> removeEmitter(qrId, emitter));
        return emitter;
    }

    @Override
    public QrStatus getStatus(String qrId) {
        return challengeStore.get(QR_PREFIX + qrId, QrSessionRecord.class)
                .map(this::toStatus)
                .orElse(new QrStatus(qrId, QrSessionState.EXPIRED, null, Instant.now(), Map.of()));
    }

    @Override
    public QrStatus handleMobileAction(String mobileUserId, String qrId, MobileAction action) {
        QrSessionRecord existing = challengeStore.get(QR_PREFIX + qrId, QrSessionRecord.class)
                .orElseThrow(() -> new IllegalStateException("QR session expired or not found: " + qrId));

        QrSessionRecord updated = switch (action) {
            case SCAN -> new QrSessionRecord(
                    existing.qrId(), existing.flowId(), QrSessionState.SCANNED,
                    mobileUserId, null, existing.expiresAt(), existing.deviceInfo()
            );
            case APPROVE -> {
                String exchangeToken = UUID.randomUUID().toString();
                challengeStore.put(EXCHANGE_PREFIX + exchangeToken, mobileUserId, Duration.ofSeconds(60));
                yield new QrSessionRecord(
                        existing.qrId(), existing.flowId(), QrSessionState.CONFIRMED,
                        mobileUserId, exchangeToken, existing.expiresAt(), existing.deviceInfo()
                );
            }
            case REJECT -> new QrSessionRecord(
                    existing.qrId(), existing.flowId(), QrSessionState.REJECTED,
                    mobileUserId, null, existing.expiresAt(), existing.deviceInfo()
            );
        };

        challengeStore.update(QR_PREFIX + qrId, updated);
        QrStatus status = toStatus(updated);
        broadcast(qrId, status);
        return status;
    }

    private void broadcast(String qrId, QrStatus status) {
        List<SseEmitter> list = emitters.get(qrId);
        if (list == null) {
            return;
        }
        for (SseEmitter emitter : list) {
            try {
                emitter.send(SseEmitter.event().name("qr-status").data(status));
                if (status.state() == QrSessionState.CONFIRMED || status.state() == QrSessionState.REJECTED) {
                    emitter.complete();
                }
            } catch (IOException ex) {
                removeEmitter(qrId, emitter);
            }
        }
    }

    private void removeEmitter(String qrId, SseEmitter emitter) {
        List<SseEmitter> list = emitters.get(qrId);
        if (list != null) {
            list.remove(emitter);
        }
    }

    private QrStatus toStatus(QrSessionRecord record) {
        return new QrStatus(record.qrId(), record.state(), record.exchangeToken(), record.expiresAt(), record.deviceInfo());
    }
}
