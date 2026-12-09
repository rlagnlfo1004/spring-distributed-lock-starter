package io.github.rlagnlfo1004.distributedlock.aop;

import io.github.rlagnlfo1004.distributedlock.DistributedLock;
import io.github.rlagnlfo1004.distributedlock.LockExecutor;
import io.github.rlagnlfo1004.distributedlock.LockOptions;
import java.lang.reflect.Method;
import java.time.Duration;
import org.aopalliance.intercept.MethodInterceptor;
import org.aopalliance.intercept.MethodInvocation;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.annotation.AnnotatedElementUtils;

/**
 * &#64;DistributedLock 이 붙은 메서드 호출을 가로채 LockExecutor 안에서 실행한다.
 *
 * LockExecutor 는 처음 호출될 때 꺼낸다. 어드바이저는 다른 빈보다 먼저 만들어지는데, 그때 RedissonClient 까지 함께 만들면 그
 * 빈들이 프록시 대상에서 빠지기 때문이다.
 */
public class DistributedLockInterceptor implements MethodInterceptor {

    private final ObjectProvider<LockExecutor> executor;
    private final LockKeyResolver keyResolver = new LockKeyResolver();

    public DistributedLockInterceptor(ObjectProvider<LockExecutor> executor) {
        this.executor = executor;
    }

    @Override
    public Object invoke(MethodInvocation invocation) throws Throwable {
        Object target = invocation.getThis();
        Class<?> targetClass = target != null ? AopUtils.getTargetClass(target) : null;
        Method method = AopUtils.getMostSpecificMethod(invocation.getMethod(), targetClass);
        DistributedLock annotation = AnnotatedElementUtils.findMergedAnnotation(method, DistributedLock.class);
        if (annotation == null) {
            return invocation.proceed();
        }
        String key = keyResolver.resolve(annotation.key(), method, invocation.getArguments(), target);
        String metricName = annotation.name().isBlank()
                ? method.getDeclaringClass().getSimpleName() + "." + method.getName()
                : annotation.name();
        LockOptions options = new LockOptions(annotation.name(), key, metricName,
                toDuration(annotation.waitTime(), annotation), toDuration(annotation.leaseTime(), annotation));
        return executor.getObject().execute(options, invocation::proceed);
    }

    /** 음수는 "설정의 기본값을 쓴다" 는 뜻이라서 null 로 넘긴다. */
    private static Duration toDuration(long value, DistributedLock annotation) {
        return value < 0 ? null : Duration.ofMillis(annotation.timeUnit().toMillis(value));
    }
}
