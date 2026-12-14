package io.github.rlagnlfo1004.distributedlock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.github.rlagnlfo1004.distributedlock.metrics.LockMetrics;
import io.github.rlagnlfo1004.distributedlock.metrics.MicrometerLockMetrics;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.Test;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.boot.SpringBootVersion;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Spring Boot 3 의존성만 있는 서비스에서 스타터가 동작하는지 확인한다. 서비스와 같은 방식(@EnableAutoConfiguration 이
 * AutoConfiguration.imports 를 읽는 방식)으로 띄우고, MeterRegistry 도 직접 만들지 않고 Actuator 의 자동 구성에 맡긴다.
 * 나머지 동작은 src/test 의 테스트를 Boot 3 의존성으로 다시 실행해서 확인한다.
 */
class Boot3CompatibilityTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(Service.class);

    @Test
    void Spring_Boot_3_에서_돌고_있다() {
        assertThat(SpringBootVersion.getVersion()).startsWith("3.");
    }

    @Test
    void 자동_구성만으로_락을_잡고_Actuator_의_MeterRegistry_에_지표를_남긴다() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(LockMetrics.class)).isInstanceOf(MicrometerLockMetrics.class);

            context.getBean(OrderService.class).pay(42L);

            verify(context.getBean(RedissonClient.class)).getLock("lock:order:42");
            verify(context.getBean(RLock.class)).unlock();
            assertThat(context.getBean(MeterRegistry.class).get("distributed.lock.acquire")
                    .tag("name", "order").tag("result", "acquired").timer().count()).isEqualTo(1);
        });
    }

    @Test
    void enabled_가_false_면_아무것도_등록하지_않는다() {
        runner.withPropertyValues("platform.distributed-lock.enabled=false").run(context -> assertThat(context)
                .hasNotFailed()
                .doesNotHaveBean(LockExecutor.class)
                .doesNotHaveBean("distributedLockAdvisor"));
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    static class Service {

        @Bean
        RLock lock() throws InterruptedException {
            RLock lock = mock(RLock.class);
            when(lock.tryLock(anyLong(), any())).thenReturn(true);
            return lock;
        }

        @Bean
        RedissonClient redissonClient(RLock lock) {
            RedissonClient client = mock(RedissonClient.class);
            when(client.getLock(anyString())).thenReturn(lock);
            return client;
        }

        @Bean
        OrderService orderService() {
            return new OrderService();
        }
    }

    static class OrderService {

        @DistributedLock(name = "order", key = "#orderId")
        public void pay(Long orderId) {
        }
    }
}
