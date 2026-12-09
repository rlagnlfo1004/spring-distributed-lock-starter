package io.github.rlagnlfo1004.distributedlock;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.core.Ordered;

@ConfigurationProperties(prefix = "platform.distributed-lock")
public class DistributedLockProperties {

    /** 바깥 트랜잭션 안에서 락 메서드가 불렸을 때의 동작. */
    public enum OuterTransaction {
        /** 락을 메서드가 끝날 때 풀지 않고, 바깥 트랜잭션이 커밋되거나 롤백된 뒤에 푼다. */
        RELEASE_AFTER_COMPLETION,
        /** 락을 잡지 않고 예외를 던진다. 락을 항상 트랜잭션 바깥에서 잡도록 강제하고 싶을 때 쓴다. */
        FAIL
    }

    /** 이 스타터의 자동 설정을 켤지 정한다. */
    private boolean enabled = true;

    /** Redis 키 앞에 붙이는 접두어. 여러 서비스가 Redis 하나를 같이 쓰면 "서비스이름:lock:" 처럼 바꾼다. */
    private String keyPrefix = "lock:";

    /** 락을 기다리는 최대 시간의 기본값. 애노테이션의 waitTime 이 우선한다. */
    private Duration waitTime = Duration.ofSeconds(5);

    /**
     * 락을 잡고 있을 최대 시간의 기본값. 비워 두면 만료 시간을 정하지 않고 Redisson watchdog 이 메서드가 끝날 때까지 연장한다.
     * 값을 정하면 작업이 그보다 길어질 때 락이 먼저 풀린다.
     */
    private Duration leaseTime;

    /** 락을 잡고 있던 시간이 이 값을 넘으면 WARN 로그를 남긴다. */
    private Duration longHoldThreshold = Duration.ofSeconds(10);

    /**
     * 락 어드바이저의 순서. 숫자가 작을수록 바깥에서 감싼다. 트랜잭션 어드바이저(기본 LOWEST_PRECEDENCE)보다 작아야 커밋이 끝난
     * 뒤에 락이 풀린다.
     */
    private int order = Ordered.HIGHEST_PRECEDENCE + 100;

    private OuterTransaction outerTransaction = OuterTransaction.RELEASE_AFTER_COMPLETION;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getKeyPrefix() {
        return keyPrefix;
    }

    public void setKeyPrefix(String keyPrefix) {
        this.keyPrefix = keyPrefix == null ? "" : keyPrefix;
    }

    public Duration getWaitTime() {
        return waitTime;
    }

    public void setWaitTime(Duration waitTime) {
        if (waitTime == null || waitTime.isNegative()) {
            throw new IllegalArgumentException("platform.distributed-lock.wait-time 은 0 이상이어야 합니다: " + waitTime);
        }
        this.waitTime = waitTime;
    }

    public Duration getLeaseTime() {
        return leaseTime;
    }

    public void setLeaseTime(Duration leaseTime) {
        if (leaseTime != null && (leaseTime.isNegative() || leaseTime.isZero())) {
            throw new IllegalArgumentException(
                    "platform.distributed-lock.lease-time 은 0 보다 커야 합니다. watchdog 을 쓰려면 값을 지웁니다: " + leaseTime);
        }
        this.leaseTime = leaseTime;
    }

    public Duration getLongHoldThreshold() {
        return longHoldThreshold;
    }

    public void setLongHoldThreshold(Duration longHoldThreshold) {
        this.longHoldThreshold = longHoldThreshold;
    }

    public int getOrder() {
        return order;
    }

    public void setOrder(int order) {
        this.order = order;
    }

    public OuterTransaction getOuterTransaction() {
        return outerTransaction;
    }

    public void setOuterTransaction(OuterTransaction outerTransaction) {
        this.outerTransaction = outerTransaction;
    }
}
