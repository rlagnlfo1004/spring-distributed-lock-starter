package io.github.rlagnlfo1004.distributedlock.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.rlagnlfo1004.distributedlock.DistributedLock;
import io.github.rlagnlfo1004.distributedlock.DistributedLockAutoConfiguration;
import io.github.rlagnlfo1004.distributedlock.LockAcquisitionException;
import io.github.rlagnlfo1004.distributedlock.LockAcquisitionException.Reason;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.redisson.api.RedissonClient;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/** 실제 Redis 로 확인한다. Docker 가 없는 환경에서는 건너뛴다. */
@Testcontainers(disabledWithoutDocker = true)
class RedisLockIntegrationTest {

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    private ApplicationContextRunner runner() {
        return new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(DistributedLockAutoConfiguration.class))
                .withUserConfiguration(TestConfig.class)
                .withPropertyValues("spring.data.redis.host=" + REDIS.getHost(),
                        "spring.data.redis.port=" + REDIS.getMappedPort(6379));
    }

    @Test
    void 동시에_100번_호출해도_재고가_정확히_100_줄어든다() {
        runner().run(context -> {
            Stock stock = context.getBean(Stock.class);
            int threads = 100;
            ExecutorService pool = Executors.newFixedThreadPool(32);
            CountDownLatch done = new CountDownLatch(threads);
            for (int i = 0; i < threads; i++) {
                pool.submit(() -> {
                    try {
                        stock.decrease("apple");
                    } finally {
                        done.countDown();
                    }
                });
            }
            assertThat(done.await(60, TimeUnit.SECONDS)).isTrue();
            pool.shutdown();

            assertThat(stock.quantity()).isEqualTo(0);
            assertThat(stock.maxConcurrent()).isEqualTo(1);
        });
    }

    @Test
    void 다른_호출이_락을_잡고_있으면_대기_시간_뒤에_예외를_던진다() {
        runner().run(context -> {
            Stock stock = context.getBean(Stock.class);
            CountDownLatch holding = new CountDownLatch(1);
            CountDownLatch release = new CountDownLatch(1);
            Thread holder = new Thread(() -> stock.hold("banana", holding, release));
            holder.start();
            assertThat(holding.await(10, TimeUnit.SECONDS)).isTrue();

            assertThatThrownBy(() -> stock.tryQuickly("banana"))
                    .isInstanceOfSatisfying(LockAcquisitionException.class, e -> {
                        assertThat(e.getReason()).isEqualTo(Reason.TIMEOUT);
                        assertThat(e.getLockName()).isEqualTo("lock:stock:banana");
                    });

            release.countDown();
            holder.join();
            // 락이 풀린 뒤에는 바로 잡힌다.
            stock.tryQuickly("banana");

            MeterRegistry registry = context.getBean(MeterRegistry.class);
            assertThat(registry.get("distributed.lock.acquire").tag("name", "stock").tag("result", "timeout").timer()
                    .count()).isEqualTo(1);
            assertThat(registry.get("distributed.lock.hold").tag("name", "stock").timer().count()).isEqualTo(2);
        });
    }

    @Test
    void leaseTime_이_없으면_watchdog_이_만료를_연장해서_긴_작업_중에도_락이_유지된다() {
        // watchdog 기본 주기(30초)는 테스트에 너무 길어서, 서비스가 RedissonClient 를 직접 등록하는 경로로 3초로 줄인다.
        runner().withUserConfiguration(ShortWatchdog.class).run(context -> {
            Stock stock = context.getBean(Stock.class);
            RedissonClient redisson = context.getBean(RedissonClient.class);
            CountDownLatch holding = new CountDownLatch(1);
            CountDownLatch release = new CountDownLatch(1);
            Thread holder = new Thread(() -> stock.hold("cherry", holding, release));
            holder.start();
            assertThat(holding.await(10, TimeUnit.SECONDS)).isTrue();

            // 처음 정한 만료 시간(3초)보다 오래 기다린다. 연장되지 않았다면 키가 사라졌을 시간이다.
            Thread.sleep(5000);

            assertThat(redisson.getLock("lock:stock:cherry").isLocked()).isTrue();
            assertThat(redisson.getLock("lock:stock:cherry").remainTimeToLive()).isPositive();

            release.countDown();
            holder.join();
            assertThat(redisson.getLock("lock:stock:cherry").isLocked()).isFalse();
        });
    }

    @Test
    void leaseTime_보다_작업이_길면_락이_먼저_풀리고_만료_지표가_올라간다() {
        runner().run(context -> {
            Stock stock = context.getBean(Stock.class);

            stock.slowWithShortLease("durian");

            MeterRegistry registry = context.getBean(MeterRegistry.class);
            assertThat(registry.get("distributed.lock.expired").tag("name", "stock").counter().count()).isEqualTo(1);
        });
    }

    @Configuration(proxyBeanMethods = false)
    static class TestConfig {

        @Bean
        MeterRegistry meterRegistry() {
            return new SimpleMeterRegistry();
        }

        @Bean
        Stock stock() {
            return new Stock();
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class ShortWatchdog {

        @Bean(destroyMethod = "shutdown")
        RedissonClient redissonClient() {
            org.redisson.config.Config config = new org.redisson.config.Config();
            config.setLockWatchdogTimeout(3000);
            config.useSingleServer().setAddress("redis://" + REDIS.getHost() + ":" + REDIS.getMappedPort(6379));
            return org.redisson.Redisson.create(config);
        }
    }

    static class Stock {

        /** 일부러 동기화하지 않은 값이다. 락이 없으면 동시 호출에서 갱신이 유실된다. */
        int quantity = 100;
        final AtomicInteger concurrent = new AtomicInteger();
        final AtomicInteger maxConcurrent = new AtomicInteger();

        /** 프록시의 필드는 비어 있으므로 값은 메서드로 읽는다. */
        public int quantity() {
            return quantity;
        }

        public int maxConcurrent() {
            return maxConcurrent.get();
        }

        @DistributedLock(name = "stock", key = "#product", waitTime = 30)
        public void decrease(String product) {
            int now = concurrent.incrementAndGet();
            maxConcurrent.accumulateAndGet(now, Math::max);
            int read = quantity;
            sleep(2);
            quantity = read - 1;
            concurrent.decrementAndGet();
        }

        @DistributedLock(name = "stock", key = "#product")
        public void hold(String product, CountDownLatch holding, CountDownLatch release) {
            holding.countDown();
            try {
                release.await(30, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        @DistributedLock(name = "stock", key = "#product", waitTime = 200, timeUnit = TimeUnit.MILLISECONDS)
        public void tryQuickly(String product) {
        }

        @DistributedLock(name = "stock", key = "#product", leaseTime = 300, waitTime = 300,
                timeUnit = TimeUnit.MILLISECONDS)
        public void slowWithShortLease(String product) {
            sleep(1000);
        }

        private static void sleep(long millis) {
            try {
                Thread.sleep(millis);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
