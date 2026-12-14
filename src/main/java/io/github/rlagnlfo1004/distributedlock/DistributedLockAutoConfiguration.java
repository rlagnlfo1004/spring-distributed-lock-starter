package io.github.rlagnlfo1004.distributedlock;

import io.github.rlagnlfo1004.distributedlock.aop.DistributedLockInterceptor;
import io.github.rlagnlfo1004.distributedlock.aop.LockAutoProxyRegistrar;
import io.github.rlagnlfo1004.distributedlock.aop.LockUsageValidator;
import io.github.rlagnlfo1004.distributedlock.metrics.LockMetrics;
import io.github.rlagnlfo1004.distributedlock.metrics.MicrometerLockMetrics;
import io.github.rlagnlfo1004.distributedlock.redisson.RedissonClientFactory;
import io.micrometer.core.instrument.MeterRegistry;
import org.redisson.api.RedissonClient;
import org.springframework.aop.Advisor;
import org.springframework.aop.support.DefaultPointcutAdvisor;
import org.springframework.aop.support.annotation.AnnotationMatchingPointcut;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Role;
import org.springframework.core.Ordered;
import org.springframework.core.env.Environment;

/**
 * 의존성만 추가하면 켜지는 자동 구성이다. platform.distributed-lock.enabled=false 면 아무 빈도 만들지 않는다.
 *
 * 서비스가 RedissonClient, LockExecutor, LockMetrics 를 직접 등록하면 스타터의 빈은 물러난다(ConditionalOnMissingBean).
 * 자동 구성 순서는 Micrometer 의 MeterRegistry 가 먼저 만들어진 뒤로 잡는다. 클래스 이름을 문자열로 적은 이유는 그 모듈이
 * 없는 서비스에서도 이 클래스가 로딩되게 하기 위해서다. Spring Boot 3 와 4 는 이 클래스들의 패키지가 달라서 두 이름을 모두
 * 적는다. 클래스패스에 없는 이름은 무시된다.
 */
@AutoConfiguration(afterName = {
        "org.springframework.boot.micrometer.metrics.autoconfigure.MetricsAutoConfiguration",
        "org.springframework.boot.micrometer.metrics.autoconfigure.CompositeMeterRegistryAutoConfiguration",
        "org.springframework.boot.actuate.autoconfigure.metrics.MetricsAutoConfiguration",
        "org.springframework.boot.actuate.autoconfigure.metrics.CompositeMeterRegistryAutoConfiguration" })
@EnableConfigurationProperties(DistributedLockProperties.class)
@ConditionalOnProperty(prefix = "platform.distributed-lock", name = "enabled", havingValue = "true", matchIfMissing = true)
@Import(LockAutoProxyRegistrar.class)
public class DistributedLockAutoConfiguration {

    /** 서비스가 이미 쓰는 spring.data.redis.* 설정으로 만든다. 클러스터·센티널은 서비스가 RedissonClient 를 직접 등록한다. */
    @Bean(destroyMethod = "shutdown")
    @ConditionalOnMissingBean(RedissonClient.class)
    public RedissonClient distributedLockRedissonClient(Environment environment) {
        return RedissonClientFactory.create(environment);
    }

    @Bean
    @ConditionalOnMissingBean
    public LockExecutor lockExecutor(RedissonClient redissonClient, DistributedLockProperties properties,
            ObjectProvider<LockMetrics> metrics) {
        return new LockExecutor(redissonClient, properties, metrics.getIfAvailable(() -> LockMetrics.NOOP));
    }

    /** 락이 걸리지 않는 자리에 붙은 애노테이션과 잘못된 key 식을 시작할 때 찾아낸다. */
    @Bean
    @ConditionalOnProperty(prefix = "platform.distributed-lock", name = "validate-usage", havingValue = "true",
            matchIfMissing = true)
    public static LockUsageValidator lockUsageValidator() {
        return new LockUsageValidator();
    }

    /**
     * 포인트컷(&#64;DistributedLock 이 붙은 메서드)과 어드바이스(인터셉터)를 묶은 어드바이저. 순서를 트랜잭션 어드바이저보다 앞에
     * 두어서 락이 트랜잭션을 바깥에서 감싼다. static 과 ROLE_INFRASTRUCTURE 는 스프링이 이 빈을 "프록시를 만드는 쪽의 부품" 으로
     * 다루게 하려고 붙였다.
     */
    @Bean
    @Role(BeanDefinition.ROLE_INFRASTRUCTURE)
    public static Advisor distributedLockAdvisor(ObjectProvider<LockExecutor> lockExecutor, Environment environment) {
        DefaultPointcutAdvisor advisor = new DefaultPointcutAdvisor(
                AnnotationMatchingPointcut.forMethodAnnotation(DistributedLock.class),
                new DistributedLockInterceptor(lockExecutor));
        advisor.setOrder(environment.getProperty("platform.distributed-lock.order", Integer.class,
                Ordered.HIGHEST_PRECEDENCE + 100));
        return advisor;
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(MeterRegistry.class)
    static class MetricsConfiguration {

        @Bean
        @ConditionalOnBean(MeterRegistry.class)
        @ConditionalOnMissingBean(LockMetrics.class)
        public LockMetrics micrometerLockMetrics(MeterRegistry registry) {
            return new MicrometerLockMetrics(registry);
        }
    }
}
