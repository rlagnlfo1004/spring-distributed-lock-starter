package io.github.rlagnlfo1004.distributedlock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import io.github.rlagnlfo1004.distributedlock.metrics.LockMetrics;
import io.github.rlagnlfo1004.distributedlock.metrics.MicrometerLockMetrics;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.redisson.api.RedissonClient;
import org.springframework.aop.support.AopUtils;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@ExtendWith(OutputCaptureExtension.class)
class DistributedLockAutoConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(DistributedLockAutoConfiguration.class));

    @Test
    void 기본값이면_자동_설정이_켜지고_Redis_가_없어도_컨텍스트가_뜬다() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(RedissonClient.class);
            assertThat(context).hasSingleBean(LockExecutor.class);
        });
    }

    @Test
    void enabled_가_false_면_자동_설정이_꺼진다() {
        runner.withPropertyValues("platform.distributed-lock.enabled=false").run(context -> {
            assertThat(context).doesNotHaveBean(DistributedLockAutoConfiguration.class);
            assertThat(context).doesNotHaveBean(RedissonClient.class);
            assertThat(context).doesNotHaveBean(LockExecutor.class);
        });
    }

    @Test
    void 서비스가_RedissonClient_를_등록했으면_스타터는_만들지_않는다() {
        runner.withUserConfiguration(UserRedisson.class).run(context -> {
            assertThat(context).hasSingleBean(RedissonClient.class);
            assertThat(context.getBean(RedissonClient.class)).isSameAs(UserRedisson.CLIENT);
        });
    }

    @Test
    void AspectJ_없이도_애노테이션이_붙은_빈에_프록시가_만들어진다() {
        runner.withUserConfiguration(UserRedisson.class, Services.class).run(context -> {
            assertThat(AopUtils.isAopProxy(context.getBean(LockedService.class))).isTrue();
            assertThat(AopUtils.isAopProxy(context.getBean(PlainService.class))).isFalse();
        });
    }

    @Test
    void MeterRegistry_가_있으면_Micrometer_지표를_쓴다() {
        runner.withUserConfiguration(UserRedisson.class).withBean(MeterRegistry.class, SimpleMeterRegistry::new)
                .run(context -> assertThat(context.getBean(LockMetrics.class))
                        .isInstanceOf(MicrometerLockMetrics.class));
    }

    @Test
    void Micrometer_가_없는_서비스에서도_컨텍스트가_뜬다() {
        runner.withUserConfiguration(UserRedisson.class).withClassLoader(new FilteredClassLoader(MeterRegistry.class))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).doesNotHaveBean(LockMetrics.class);
                    assertThat(context).hasSingleBean(LockExecutor.class);
                });
    }

    @Test
    void 대기_시간이_음수면_시작할_때_실패한다() {
        runner.withUserConfiguration(UserRedisson.class).withPropertyValues("platform.distributed-lock.wait-time=-1s")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void private_메서드에_붙은_애노테이션은_시작할_때_경고한다(CapturedOutput output) {
        runner.withUserConfiguration(UserRedisson.class).withBean(MisusedService.class).run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(output).contains("distributed_lock_not_applied method=MisusedService.hidden reason=private");
        });
    }

    @Test
    void key_식이_문법에_맞지_않으면_시작할_때_실패한다() {
        runner.withUserConfiguration(UserRedisson.class).withBean(BrokenKeyService.class)
                .run(context -> assertThat(context).hasFailed().getFailure().rootCause()
                        .hasMessageContaining("#id +"));
    }

    static class MisusedService {

        @DistributedLock(key = "#id")
        private void hidden(Long id) {
        }
    }

    static class BrokenKeyService {

        @DistributedLock(key = "#id +")
        public void run(Long id) {
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class UserRedisson {

        static final RedissonClient CLIENT = mock(RedissonClient.class);

        @Bean
        RedissonClient redissonClient() {
            return CLIENT;
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class Services {

        @Bean
        LockedService lockedService() {
            return new LockedService();
        }

        @Bean
        PlainService plainService() {
            return new PlainService();
        }
    }

    static class LockedService {

        @DistributedLock(key = "#id")
        public void run(Long id) {
        }
    }

    static class PlainService {

        public void run(Long id) {
        }
    }
}
