package io.github.rlagnlfo1004.distributedlock;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.core.Ordered;

@ConfigurationProperties(prefix = "platform.distributed-lock")
public class DistributedLockProperties {

    /** 바깥 트랜잭션 안에서 락 메서드가 불렸을 때의 동작. */
    public enum OuterTransaction {
        /**
         * 락을 잡지 않고 예외를 던진다(기본값). 트랜잭션이 먼저 열려 있으면 락을 기다리는 동안 DB 커넥션을 쥐고 있게 되고, 락을
         * 잡기 전에 읽은 값이 있으면 락 안에서도 옛 값을 보게 된다. 호출 구조가 잘못된 것이므로 개발 단계에서 바로 드러나게 한다.
         */
        FAIL,
        /**
         * 락을 메서드가 끝날 때 풀지 않고, 바깥 트랜잭션이 커밋되거나 롤백된 뒤에 푼다. 기존 서비스를 옮기는 동안 쓰는 값이다.
         * 커밋 전에 락이 풀리는 문제는 막지만 FAIL 에 적은 두 문제는 남으므로, 호출될 때마다 WARN 로그를 남긴다.
         */
        RELEASE_AFTER_COMPLETION
    }

    /** 이 스타터의 자동 설정을 켤지 정한다. */
    private boolean enabled = true;

    /**
     * Redis 키 앞에 붙이는 접두어. 비워 두면 "lock:{spring.application.name}:" 을 쓰고, 애플리케이션 이름이 없으면 "lock:" 을
     * 쓴다. 여러 서비스가 Redis 하나를 같이 써도 키가 겹치지 않게 하기 위해서다. 두 서비스가 같은 락을 공유해야 하면 양쪽에
     * 같은 값을 적는다.
     */
    private String keyPrefix;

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

    private OuterTransaction outerTransaction = OuterTransaction.FAIL;

    /** 시작할 때 private·static·final 메서드에 붙은 애노테이션과 잘못된 key 식을 찾아 알릴지 정한다. */
    private boolean validateUsage = true;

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
        this.keyPrefix = keyPrefix;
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

    public boolean isValidateUsage() {
        return validateUsage;
    }

    public void setValidateUsage(boolean validateUsage) {
        this.validateUsage = validateUsage;
    }

    public OuterTransaction getOuterTransaction() {
        return outerTransaction;
    }

    public void setOuterTransaction(OuterTransaction outerTransaction) {
        this.outerTransaction = outerTransaction;
    }
}
