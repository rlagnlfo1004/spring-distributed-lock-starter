package io.github.rlagnlfo1004.distributedlock.metrics;

import java.time.Duration;

/** 락의 대기·보유·만료를 기록하는 창구. Micrometer 가 없으면 아무것도 하지 않는 구현을 쓴다. */
public interface LockMetrics {

    LockMetrics NOOP = new LockMetrics() {
    };

    /** 락을 잡으려고 기다린 시간. result 는 acquired, timeout, interrupted, error 중 하나다. */
    default void recordAcquire(String name, String result, Duration waited) {
    }

    /** 락을 잡고 있던 시간. */
    default void recordHold(String name, Duration held) {
    }

    /** 메서드가 끝나기 전에 락이 만료된 횟수. 0 이 아니면 leaseTime 이 작업 시간보다 짧다는 뜻이다. */
    default void recordExpired(String name) {
    }
}
