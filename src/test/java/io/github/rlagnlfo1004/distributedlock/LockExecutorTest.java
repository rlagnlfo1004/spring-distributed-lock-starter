package io.github.rlagnlfo1004.distributedlock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import io.github.rlagnlfo1004.distributedlock.LockAcquisitionException.Reason;
import io.github.rlagnlfo1004.distributedlock.metrics.LockMetrics;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;

class LockExecutorTest {

    private final RedissonClient redisson = mock(RedissonClient.class);
    private final RLock lock = mock(RLock.class);
    private final RecordingMetrics metrics = new RecordingMetrics();
    private final DistributedLockProperties properties = new DistributedLockProperties();
    private LockExecutor executor;

    @BeforeEach
    void setUp() {
        given(redisson.getLock("lock:order:42")).willReturn(lock);
        executor = new LockExecutor(redisson, properties, metrics);
    }

    @AfterEach
    void clearInterrupt() {
        Thread.interrupted();
    }

    @Test
    void 락을_잡고_작업을_실행한_뒤_락을_푼다() throws Throwable {
        given(lock.tryLock(5000, TimeUnit.MILLISECONDS)).willReturn(true);
        Runnable work = mock(Runnable.class);

        String result = executor.execute(LockOptions.of("order", 42L), () -> {
            work.run();
            return "done";
        });

        assertThat(result).isEqualTo("done");
        InOrder order = inOrder(lock, work);
        order.verify(lock).tryLock(5000, TimeUnit.MILLISECONDS);
        order.verify(work).run();
        order.verify(lock).unlock();
        assertThat(metrics.events).containsExactly("acquire:order:acquired", "hold:order");
    }

    @Test
    void leaseTime_이_없으면_watchdog_이_연장하도록_만료_시간_없이_잡는다() throws Throwable {
        given(lock.tryLock(5000, TimeUnit.MILLISECONDS)).willReturn(true);

        executor.execute(LockOptions.of("order", 42L), () -> null);

        verify(lock).tryLock(5000, TimeUnit.MILLISECONDS);
        verify(lock, never()).tryLock(anyLong(), anyLong(), any());
    }

    @Test
    void leaseTime_을_주면_그_시간으로_만료를_정한다() throws Throwable {
        given(lock.tryLock(1000, 3000, TimeUnit.MILLISECONDS)).willReturn(true);

        executor.execute(LockOptions.of("order", 42L).waitTime(Duration.ofSeconds(1)).leaseTime(Duration.ofSeconds(3)),
                () -> null);

        verify(lock).tryLock(1000, 3000, TimeUnit.MILLISECONDS);
    }

    @Test
    void 시간_안에_락을_잡지_못하면_작업을_실행하지_않고_예외를_던진다() throws Throwable {
        given(lock.tryLock(5000, TimeUnit.MILLISECONDS)).willReturn(false);
        Runnable work = mock(Runnable.class);

        assertThatThrownBy(() -> executor.execute(LockOptions.of("order", 42L), () -> {
            work.run();
            return null;
        })).isInstanceOfSatisfying(LockAcquisitionException.class, e -> {
            assertThat(e.getReason()).isEqualTo(Reason.TIMEOUT);
            assertThat(e.getLockName()).isEqualTo("lock:order:42");
        });

        verify(work, never()).run();
        verify(lock, never()).unlock();
        assertThat(metrics.events).containsExactly("acquire:order:timeout");
    }

    @Test
    void 기다리다_인터럽트되면_인터럽트_상태를_다시_세우고_예외를_던진다() throws Throwable {
        given(lock.tryLock(5000, TimeUnit.MILLISECONDS)).willThrow(new InterruptedException());

        assertThatThrownBy(() -> executor.execute(LockOptions.of("order", 42L), () -> null))
                .isInstanceOfSatisfying(LockAcquisitionException.class,
                        e -> assertThat(e.getReason()).isEqualTo(Reason.INTERRUPTED));

        assertThat(Thread.currentThread().isInterrupted()).isTrue();
        assertThat(metrics.events).containsExactly("acquire:order:interrupted");
    }

    @Test
    void Redis_호출이_실패하면_락_없이_실행하지_않는다() throws Throwable {
        given(lock.tryLock(5000, TimeUnit.MILLISECONDS)).willThrow(new IllegalStateException("connection refused"));
        Runnable work = mock(Runnable.class);

        assertThatThrownBy(() -> executor.execute(LockOptions.of("order", 42L), () -> {
            work.run();
            return null;
        })).isInstanceOfSatisfying(LockAcquisitionException.class,
                e -> assertThat(e.getReason()).isEqualTo(Reason.REDIS_ERROR));

        verify(work, never()).run();
        assertThat(metrics.events).containsExactly("acquire:order:error");
    }

    @Test
    void 작업이_예외를_던져도_락을_풀고_그_예외를_그대로_전달한다() throws Throwable {
        given(lock.tryLock(5000, TimeUnit.MILLISECONDS)).willReturn(true);

        assertThatThrownBy(() -> executor.execute(LockOptions.of("order", 42L), () -> {
            throw new IllegalArgumentException("재고 부족");
        })).isInstanceOf(IllegalArgumentException.class).hasMessage("재고 부족");

        verify(lock).unlock();
    }

    @Test
    void 작업이_끝나기_전에_락이_만료됐으면_결과는_돌려주고_만료를_지표로_남긴다() throws Throwable {
        given(lock.tryLock(5000, 1000, TimeUnit.MILLISECONDS)).willReturn(true);
        willThrow(new IllegalMonitorStateException("not locked by current thread")).given(lock).unlock();

        String result = executor.execute(LockOptions.of("order", 42L).leaseTime(Duration.ofSeconds(1)), () -> "done");

        assertThat(result).isEqualTo("done");
        assertThat(metrics.events).containsExactly("acquire:order:acquired", "expired:order", "hold:order");
    }

    @Test
    void 락_해제에서_Redis_오류가_나도_작업_결과를_가리지_않는다() throws Throwable {
        given(lock.tryLock(5000, TimeUnit.MILLISECONDS)).willReturn(true);
        willThrow(new IllegalStateException("connection reset")).given(lock).unlock();

        assertThat(executor.<String>execute(LockOptions.of("order", 42L), () -> "done")).isEqualTo("done");
    }

    @Test
    void name_이_없으면_Redis_키에_접두어와_key_만_쓴다() throws Throwable {
        RLock plain = mock(RLock.class);
        given(redisson.getLock("lock:42")).willReturn(plain);
        given(plain.tryLock(5000, TimeUnit.MILLISECONDS)).willReturn(true);

        executor.execute(LockOptions.of("", 42L), () -> null);

        verify(plain).unlock();
    }

    @Test
    void 접두어를_바꾸면_Redis_키에_반영된다() throws Throwable {
        properties.setKeyPrefix("shop:lock:");
        RLock prefixed = mock(RLock.class);
        given(redisson.getLock("shop:lock:order:42")).willReturn(prefixed);
        given(prefixed.tryLock(5000, TimeUnit.MILLISECONDS)).willReturn(true);

        new LockExecutor(redisson, properties, metrics).execute(LockOptions.of("order", 42L), () -> null);

        verify(prefixed).unlock();
    }

    @Test
    void key_가_비어_있으면_락을_만들지_않는다() {
        assertThatThrownBy(() -> LockOptions.of("order", " ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> LockOptions.of("order", null)).isInstanceOf(IllegalArgumentException.class);
    }

    static class RecordingMetrics implements LockMetrics {

        final List<String> events = new ArrayList<>();

        @Override
        public void recordAcquire(String name, String result, Duration waited) {
            events.add("acquire:" + name + ":" + result);
        }

        @Override
        public void recordHold(String name, Duration held) {
            events.add("hold:" + name);
        }

        @Override
        public void recordExpired(String name) {
            events.add("expired:" + name);
        }
    }
}
