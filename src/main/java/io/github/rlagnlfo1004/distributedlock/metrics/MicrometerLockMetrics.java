package io.github.rlagnlfo1004.distributedlock.metrics;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Duration;

/**
 * Micrometer 지표. Prometheus 에서는 distributed_lock_acquire_seconds, distributed_lock_hold_seconds,
 * distributed_lock_expired_total 로 보인다. 태그에는 락의 종류(name)만 넣고 key 는 넣지 않는다. 주문 번호 같은 값이 태그가 되면
 * 시계열 수가 끝없이 늘어나기 때문이다.
 */
public class MicrometerLockMetrics implements LockMetrics {

    private final MeterRegistry registry;

    public MicrometerLockMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    @Override
    public void recordAcquire(String name, String result, Duration waited) {
        Timer.builder("distributed.lock.acquire")
                .description("분산락을 잡으려고 기다린 시간")
                .tag("name", name)
                .tag("result", result)
                .register(registry)
                .record(waited);
    }

    @Override
    public void recordHold(String name, Duration held) {
        Timer.builder("distributed.lock.hold")
                .description("분산락을 잡고 있던 시간")
                .tag("name", name)
                .register(registry)
                .record(held);
    }

    @Override
    public void recordExpired(String name) {
        Counter.builder("distributed.lock.expired")
                .description("메서드가 끝나기 전에 분산락이 만료된 횟수")
                .tag("name", name)
                .register(registry)
                .increment();
    }
}
