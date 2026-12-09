package io.github.rlagnlfo1004.distributedlock;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.concurrent.TimeUnit;

/**
 * 메서드를 분산락 안에서 실행한다. 락을 잡고, 메서드(트랜잭션 포함)를 끝낸 뒤, 락을 푼다.
 *
 * <pre>
 * &#64;DistributedLock(name = "order", key = "#orderId")
 * &#64;Transactional
 * public void pay(Long orderId) { ... }
 * </pre>
 *
 * 같은 클래스 안에서 this 로 부르면 프록시를 거치지 않으므로 락이 걸리지 않는다. 스프링의 &#64;Transactional 과 같은 제약이다.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface DistributedLock {

    /**
     * 락을 구분하는 값을 만드는 SpEL 식. 메서드 파라미터를 #이름 으로 쓴다. 예: "#orderId", "#request.memberId".
     * 결과가 null 이거나 빈 문자열이면 예외를 던진다. 모든 요청이 같은 락을 잡는 사고를 막기 위해서다.
     */
    String key();

    /**
     * 락의 종류. Redis 키는 "접두어 + name + ':' + key" 가 되고, 지표의 name 태그에도 이 값을 쓴다. 비워 두면 Redis 키에는
     * key 만 쓰고, 지표 태그에는 "클래스.메서드" 를 쓴다. 서로 다른 메서드가 같은 자원을 보호하려면 같은 name 과 key 를 쓴다.
     */
    String name() default "";

    /** 락을 기다리는 최대 시간. 음수면 platform.distributed-lock.wait-time(기본 5초)을 쓴다. 0 이면 기다리지 않는다. */
    long waitTime() default -1;

    /**
     * 락을 잡고 있을 최대 시간. 음수면 platform.distributed-lock.lease-time 을 쓰고, 그 값도 없으면 만료 시간을 정하지 않고
     * Redisson watchdog 이 메서드가 끝날 때까지 만료를 연장한다.
     */
    long leaseTime() default -1;

    /** waitTime 과 leaseTime 의 단위. */
    TimeUnit timeUnit() default TimeUnit.SECONDS;
}
