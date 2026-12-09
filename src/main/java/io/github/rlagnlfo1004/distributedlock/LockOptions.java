package io.github.rlagnlfo1004.distributedlock;

import java.time.Duration;

/**
 * 락 한 번의 실행 조건.
 *
 * @param name 락의 종류. Redis 키의 중간 부분이 된다. 비어 있으면 키에 넣지 않는다
 * @param key 락을 구분하는 값(주문 번호 등)
 * @param metricName 지표의 name 태그. 값의 종류가 적어야 하므로 key 를 넣지 않는다
 * @param waitTime 기다리는 최대 시간. null 이면 설정의 기본값
 * @param leaseTime 잡고 있을 최대 시간. null 이면 설정의 기본값, 그것도 없으면 watchdog 이 연장한다
 */
public record LockOptions(String name, String key, String metricName, Duration waitTime, Duration leaseTime) {

    public LockOptions {
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("분산락의 key 가 비어 있습니다. 모든 호출이 같은 락을 잡게 되므로 실행하지 않습니다.");
        }
        name = name == null ? "" : name.strip();
        metricName = metricName == null || metricName.isBlank() ? (name.isEmpty() ? "unnamed" : name) : metricName;
    }

    public static LockOptions of(String name, Object key) {
        return new LockOptions(name, key == null ? null : key.toString(), null, null, null);
    }

    public LockOptions waitTime(Duration waitTime) {
        return new LockOptions(name, key, metricName, waitTime, leaseTime);
    }

    public LockOptions leaseTime(Duration leaseTime) {
        return new LockOptions(name, key, metricName, waitTime, leaseTime);
    }
}
