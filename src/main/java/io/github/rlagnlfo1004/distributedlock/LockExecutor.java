package io.github.rlagnlfo1004.distributedlock;

import io.github.rlagnlfo1004.distributedlock.DistributedLockProperties.OuterTransaction;
import io.github.rlagnlfo1004.distributedlock.LockAcquisitionException.Reason;
import io.github.rlagnlfo1004.distributedlock.metrics.LockMetrics;
import io.github.rlagnlfo1004.distributedlock.support.TransactionBoundary;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 락을 잡고, 작업을 실행하고, 락을 푸는 순서를 한곳에서 책임진다. &#64;DistributedLock 도 결국 이 클래스를 부른다. 애노테이션을
 * 붙이기 어려운 곳에서는 빈으로 주입받아 직접 쓴다.
 *
 * <pre>
 * lockExecutor.execute(LockOptions.of("order", orderId), () -> orderService.pay(orderId));
 * </pre>
 */
public class LockExecutor {

    private static final Logger log = LoggerFactory.getLogger(LockExecutor.class);

    private final RedissonClient redisson;
    private final DistributedLockProperties properties;
    private final LockMetrics metrics;
    private final String keyPrefix;

    public LockExecutor(RedissonClient redisson, DistributedLockProperties properties, LockMetrics metrics) {
        this(redisson, properties, metrics, null);
    }

    /**
     * @param applicationName spring.application.name. 접두어를 따로 정하지 않았을 때 "lock:{이름}:" 을 만드는 데 쓴다
     */
    public LockExecutor(RedissonClient redisson, DistributedLockProperties properties, LockMetrics metrics,
            String applicationName) {
        this.redisson = redisson;
        this.properties = properties;
        this.metrics = metrics;
        this.keyPrefix = keyPrefix(properties.getKeyPrefix(), applicationName);
    }

    static String keyPrefix(String configured, String applicationName) {
        if (configured != null) {
            return configured;
        }
        return applicationName == null || applicationName.isBlank() ? "lock:" : "lock:" + applicationName.strip() + ":";
    }

    public <T> T execute(LockOptions options, LockAction<T> action) throws Throwable {
        String lockName = lockName(options);
        String metricName = options.metricName();
        Duration waitTime = options.waitTime() != null ? options.waitTime() : properties.getWaitTime();
        Duration leaseTime = options.leaseTime() != null ? options.leaseTime() : properties.getLeaseTime();

        boolean outerTransaction = TransactionBoundary.isTransactionActive();
        if (outerTransaction && properties.getOuterTransaction() == OuterTransaction.FAIL) {
            throw new IllegalStateException("이미 트랜잭션이 열린 상태에서 분산락 '" + lockName + "' 을 잡으려고 했습니다. "
                    + "락은 트랜잭션 바깥에서 잡아야 합니다. 바깥 메서드의 @Transactional 을 락 메서드 안쪽으로 옮기거나, "
                    + "옮기는 동안에는 platform.distributed-lock.outer-transaction=release-after-completion 을 씁니다.");
        }
        if (outerTransaction) {
            log.warn("distributed_lock_inside_transaction lock={} : 트랜잭션이 열린 뒤에 락을 잡습니다. 락을 기다리는 동안 "
                    + "DB 커넥션을 쥐고 있고, 락을 잡기 전에 읽은 값은 최신이 아닐 수 있습니다.", lockName);
        }

        RLock lock = acquire(lockName, metricName, waitTime, leaseTime);
        long heldSince = System.nanoTime();
        Runnable release = () -> release(lock, lockName, metricName, leaseTime, heldSince);

        if (outerTransaction) {
            // 메서드가 끝나도 바깥 트랜잭션은 아직 커밋 전이다. 지금 풀면 다음 호출이 커밋 전의 값을 읽는다.
            try {
                TransactionBoundary.afterCompletion(release);
            } catch (RuntimeException e) {
                release.run();
                throw e;
            }
            return action.run();
        }
        try {
            return action.run();
        } finally {
            release.run();
        }
    }

    private RLock acquire(String lockName, String metricName, Duration waitTime, Duration leaseTime) {
        long startedAt = System.nanoTime();
        boolean acquired;
        try {
            RLock lock = redisson.getLock(lockName);
            // leaseTime 을 넘기지 않으면 Redisson watchdog 이 락을 잡고 있는 동안 만료 시간을 계속 연장한다.
            acquired = leaseTime == null
                    ? lock.tryLock(waitTime.toMillis(), TimeUnit.MILLISECONDS)
                    : lock.tryLock(waitTime.toMillis(), leaseTime.toMillis(), TimeUnit.MILLISECONDS);
            if (acquired) {
                metrics.recordAcquire(metricName, "acquired", elapsed(startedAt));
                return lock;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            metrics.recordAcquire(metricName, "interrupted", elapsed(startedAt));
            throw new LockAcquisitionException(lockName, Reason.INTERRUPTED,
                    "분산락 '" + lockName + "' 을 기다리는 중에 인터럽트됐습니다.", e);
        } catch (RuntimeException e) {
            metrics.recordAcquire(metricName, "error", elapsed(startedAt));
            throw new LockAcquisitionException(lockName, Reason.REDIS_ERROR,
                    "분산락 '" + lockName + "' 을 잡는 중에 Redis 호출이 실패했습니다. 락 없이 실행하지 않습니다.", e);
        }
        metrics.recordAcquire(metricName, "timeout", elapsed(startedAt));
        throw new LockAcquisitionException(lockName, Reason.TIMEOUT,
                "분산락 '" + lockName + "' 을 " + waitTime.toMillis() + "ms 안에 잡지 못했습니다.", null);
    }

    /** 락 해제에서 생긴 문제는 로그와 지표로만 남긴다. 작업은 이미 끝났으므로 여기서 예외를 던지면 호출한 쪽이 결과를 잘못 판단한다. */
    private void release(RLock lock, String lockName, String metricName, Duration leaseTime, long heldSince) {
        Duration held = elapsed(heldSince);
        try {
            lock.unlock();
        } catch (IllegalMonitorStateException e) {
            metrics.recordExpired(metricName);
            log.error("distributed_lock_expired lock={} held_ms={} lease_ms={} : 작업이 끝나기 전에 락이 만료됐습니다. "
                    + "그 사이에 다른 호출이 같은 락을 잡았을 수 있습니다.", lockName, held.toMillis(),
                    leaseTime == null ? "-" : leaseTime.toMillis());
        } catch (RuntimeException e) {
            log.warn("distributed_lock_unlock_failed lock={} held_ms={} error={}", lockName, held.toMillis(),
                    e.toString());
        }
        metrics.recordHold(metricName, held);
        Duration threshold = properties.getLongHoldThreshold();
        if (threshold != null && held.compareTo(threshold) > 0) {
            log.warn("distributed_lock_long_hold lock={} held_ms={} threshold_ms={}", lockName, held.toMillis(),
                    threshold.toMillis());
        }
    }

    private String lockName(LockOptions options) {
        String name = options.name().isEmpty() ? "" : options.name() + ":";
        return keyPrefix + name + options.key();
    }

    private static Duration elapsed(long sinceNanos) {
        return Duration.ofNanos(System.nanoTime() - sinceNanos);
    }
}
