# spring-distributed-lock-starter

Redis 분산락 스타터

메서드에 `@DistributedLock(key = "#orderId")` 하나를 붙이면 Redisson 기반 분산락 안에서 실행됩니다. 락이 트랜잭션을 바깥에서 감싸므로 커밋이 끝난 뒤에 락이 풀리고, 작업이 길어지면 watchdog이 만료 시간을 연장합니다. 락을 잡지 못하면 예외를 던지고, 대기 시간·보유 시간·만료 횟수를 지표로 내보냅니다.

## 쓰기 전에 확인할 것

DB에서 풀 수 있는 문제에는 분산락을 쓰지 않습니다.

| 상황 | 먼저 쓸 방법 |
| --- | --- |
| 단순 차감 | `UPDATE stock SET qty = qty - 1 WHERE id = ? AND qty > 0` 같은 원자적 UPDATE 한 번 |
| 중복 생성 | 유니크 제약 조건 |
| 충돌이 드문 수정 | `@Version` 낙관적 락 |

분산락은 다음 두 경우에 씁니다.

- 충돌이 잦은 구간에서 대기하는 요청을 DB 밖으로 빼야 할 때입니다. DB 락은 기다리는 요청도 커넥션을 하나씩 쥐지만, Redis 락은 락을 잡은 요청만 커넥션을 씁니다.
- DB 행 하나로 표현할 수 없는 구간을 보호할 때입니다. 아직 없는 행(같은 주문의 중복 생성), 외부 API 호출, 여러 DB에 걸친 작업이 여기에 해당합니다.

분산락은 동시 진입을 줄이는 장치입니다. 한 번의 중복도 허용되지 않는 데이터의 최종 정합성은 DB 제약 조건이나 버전 컬럼으로 보장합니다.

## 제공하는 기능

| 기능 | 하는 일 |
| --- | --- |
| 애노테이션 | `@DistributedLock(name = "order", key = "#orderId")`를 붙인 메서드를 락 안에서 실행합니다. `key`는 SpEL 식입니다 |
| 트랜잭션 순서 | 락 획득 → 트랜잭션 시작 → 커밋 → 락 해제 순서를 보장합니다. 이미 트랜잭션이 열린 상태에서 불리면 예외를 던집니다 |
| 키 규약 | Redis 키를 `lock:{name}:{key}` 형식으로 만듭니다 |
| 오용 방지 | 시작할 때 `private`·`static`·`final` 메서드에 붙은 애노테이션을 경고하고, 잘못된 `key` 식은 시작을 실패시킵니다 |
| 만료 연장 | `leaseTime`을 정하지 않으면 Redisson watchdog이 메서드가 끝날 때까지 만료 시간을 연장합니다 |
| 획득 실패 | 대기 시간 안에 잡지 못하거나 Redis 호출이 실패하면 메서드를 실행하지 않고 `LockAcquisitionException`을 던집니다 |
| 지표 | Micrometer가 있으면 대기 시간, 보유 시간, 만료 횟수를 내보냅니다 |
| 직접 호출 | 애노테이션을 붙이기 어려운 곳에서는 `LockExecutor` 빈을 주입받아 씁니다 |

## 사용 방법

```groovy
dependencies {
    implementation 'io.github.rlagnlfo1004:spring-distributed-lock-starter:0.0.1-SNAPSHOT'
}
```

서비스가 이미 쓰고 있는 `spring.data.redis.host`, `port`, `password`, `database`, `ssl.enabled`, `url` 설정으로 Redis에 연결합니다. 따로 추가할 설정은 없습니다.

```java
@DistributedLock(name = "order", key = "#orderId")
@Transactional
public void pay(Long orderId) {
    // 같은 주문 번호로는 한 번에 한 호출만 이 안에 들어옵니다.
}
```

Redis 키는 `lock:order:42`가 됩니다. `key`에는 `#request.memberId`나 `#couponCode + ':' + #memberId`처럼 SpEL 식을 쓸 수 있습니다.

기본값을 바꿀 때만 설정을 씁니다.

```yaml
platform:
  distributed-lock:
    enabled: true                 # false면 스타터 전체를 끕니다
    key-prefix: "lock:"           # Redis 키 접두어. 여러 서비스가 Redis 하나를 같이 쓰게 되면 "서비스이름:lock:"으로 바꿉니다
    wait-time: 5s                 # 락을 기다리는 최대 시간
    lease-time:                   # 비워 두면 watchdog이 연장합니다. 값을 정하면 그 시간 뒤에 락이 풀립니다
    long-hold-threshold: 10s      # 락을 이보다 오래 잡고 있었으면 WARN 로그를 남깁니다
    outer-transaction: fail       # 이미 트랜잭션이 열린 상태에서 불리면 예외를 던집니다. 아래 "바깥 트랜잭션" 참고
    validate-usage: true          # 시작할 때 락이 걸리지 않는 자리의 애노테이션을 찾아 알립니다
    order: -2147483548            # 어드바이저 순서. 트랜잭션 어드바이저보다 작아야 합니다
```

메서드마다 다르게 하려면 애노테이션에 적습니다.

```java
@DistributedLock(name = "coupon", key = "#couponCode", waitTime = 0)                 // 기다리지 않고 바로 실패
@DistributedLock(name = "settle", key = "#date", waitTime = 3, leaseTime = 60)       // 60초 뒤에는 무조건 풀림
```

`waitTime = 0`은 결제 버튼 연타나 같은 주문의 중복 생성처럼 기다릴 이유가 없는 중복 요청을 막을 때 씁니다. 기본값(5초 대기)은 재고 차감처럼 순서대로 처리해야 하는 작업에 맞춘 값입니다.

### 바깥 트랜잭션

락은 트랜잭션보다 먼저 잡아야 합니다. 트랜잭션이 먼저 열려 있으면 락을 기다리는 동안 DB 커넥션을 쥐고 있게 되고, 락을 잡기 전에 읽은 값이 있으면 락 안에서도 옛 값을 보게 됩니다. 그래서 이미 트랜잭션이 열린 상태에서 락 메서드가 불리면 기본으로 `IllegalStateException`을 던집니다.

```java
@Transactional                       // 바깥에서 트랜잭션이 먼저 열립니다
public void order(Long productId) {
    stockService.decrease(productId);   // @DistributedLock 메서드: 예외가 납니다
}
```

바깥 메서드의 `@Transactional`을 락 메서드 안쪽으로 옮기면 해결됩니다. 기존 서비스를 한 번에 고치기 어려우면 `outer-transaction: release-after-completion`으로 두고 옮깁니다. 이 값에서는 바깥 트랜잭션이 커밋되거나 롤백된 뒤에 락을 풀고, 호출될 때마다 `distributed_lock_inside_transaction` WARN 로그를 남깁니다.

### 락을 잡지 못했을 때

`LockAcquisitionException`이 나면 메서드는 한 줄도 실행되지 않은 상태입니다. `getReason()`으로 원인을 구분합니다.

| 원인 | 뜻 |
| --- | --- |
| `TIMEOUT` | 대기 시간 안에 잡지 못했습니다. 다른 호출이 락을 잡고 있습니다 |
| `INTERRUPTED` | 기다리는 동안 스레드가 인터럽트됐습니다. 인터럽트 상태는 다시 세워 둡니다 |
| `REDIS_ERROR` | Redis에 연결하지 못했거나 명령이 실패했습니다. 락 없이 실행하지 않습니다 |

HTTP 응답으로 바꾸는 일은 서비스의 `@ExceptionHandler`가 맡습니다. 서비스마다 응답 형식이 다르기 때문에 스타터는 정하지 않습니다.

### 로그와 지표

```
distributed_lock_expired lock=lock:stock:durian held_ms=1005 lease_ms=300 : 작업이 끝나기 전에 락이 만료됐습니다. 그 사이에 다른 호출이 같은 락을 잡았을 수 있습니다.
distributed_lock_long_hold lock=lock:order:42 held_ms=12031 threshold_ms=10000
```

| 지표 (Prometheus 이름) | 태그 | 의미 |
| --- | --- | --- |
| `distributed_lock_acquire_seconds` | `name`, `result`(acquired, timeout, interrupted, error) | 락을 잡으려고 기다린 시간 |
| `distributed_lock_hold_seconds` | `name` | 락을 잡고 있던 시간 |
| `distributed_lock_expired_total` | `name` | 메서드가 끝나기 전에 락이 만료된 횟수. 0이 아니면 `leaseTime`이 작업보다 짧습니다 |

`name` 태그에는 애노테이션의 `name`을 쓰고, 비어 있으면 `클래스.메서드`를 씁니다. 주문 번호 같은 `key`는 태그에 넣지 않습니다.

### 직접 호출

```java
lockExecutor.execute(LockOptions.of("order", orderId), () -> orderService.pay(orderId));
```

## 자동으로 적용되지 않는 경우

- 같은 클래스 안에서 `this.pay(...)`로 부르면 프록시를 거치지 않으므로 락이 걸리지 않습니다. `@Transactional`과 같은 제약입니다. 다른 빈으로 옮기거나 `LockExecutor`를 직접 씁니다.
- `key`의 `#orderId`는 파라미터 이름으로 찾습니다. Spring Boot Gradle 플러그인은 `-parameters` 옵션을 기본으로 켜므로 보통은 신경 쓰지 않아도 됩니다. 결과가 null이거나 비어 있으면 예외를 던집니다.
- Redis 클러스터나 센티널을 쓰는 서비스는 `RedissonClient` 빈을 직접 등록합니다. 그러면 스타터는 클라이언트를 만들지 않고 그 빈을 씁니다.
- `private`, `static`, `final` 메서드는 프록시가 가로채지 못합니다. 시작할 때 `distributed_lock_not_applied` WARN 로그로 알립니다.
- `name`을 비우면 Redis 키가 `lock:42`처럼 `key`만으로 만들어집니다. 주문 42번과 쿠폰 42번이 같은 락을 잡게 되므로 `name`을 적는 것을 권장합니다.

## 한계

- `leaseTime`을 정했는데 작업이 그보다 길어지면 락이 먼저 풀립니다. 스타터는 이 상황을 ERROR 로그와 `distributed_lock_expired_total` 지표로 알리지만, 이미 커밋된 작업을 되돌리지는 못합니다. 작업 시간을 예측하기 어려우면 `leaseTime`을 비워 watchdog을 씁니다.
- watchdog은 프로세스가 살아 있는 동안 락을 계속 연장합니다. 작업이 멈춘 채 끝나지 않으면 락도 풀리지 않습니다. 보유 시간이 `long-hold-threshold`를 넘었는지는 작업이 끝난 뒤에야 로그와 지표로 남습니다.
- fencing token과 Redlock은 제공하지 않습니다. 토큰을 검사하는 쪽은 DB와 도메인 코드이고, 그렇게 DB 조건을 바꿀 수 있다면 버전 컬럼으로 같은 장애를 막을 수 있기 때문입니다.
- watchdog을 쓰더라도 프로세스가 오래 멈추거나(긴 GC 등) Redis가 장애 조치로 넘어가면 두 호출이 동시에 락을 가졌다고 믿는 순간이 생길 수 있습니다. 돈이나 재고처럼 한 번의 중복도 허용되지 않는 데이터는 DB의 유니크 제약이나 버전 컬럼(낙관적 락)을 함께 둡니다.

## 요구 사항

- Java 17 이상
- Spring Boot 3.4 이상의 3.x, 또는 Spring Boot 4.x
- Redis (단일 서버는 설정 없이 연결합니다)

스타터는 Spring Boot 3과 4에 공통으로 있는 API만 쓰므로 jar 하나로 두 버전에서 동작합니다. 빌드할 때 같은 테스트를 Spring Boot 3.4.4와 4.1.0으로 각각 실행합니다(`./gradlew test boot3Test`). 실제 Redis를 쓰는 테스트는 Docker가 없으면 건너뜁니다.

스타터는 서비스의 Spring Boot 버전을 바꾸지 않습니다. 다만 Redisson 4.8.0이 Netty 4.2와 Reactor 3.8을 요구하므로, Spring Boot 3 서비스에서는 BOM을 가져오는 방식에 따라 이 라이브러리들의 버전이 달라집니다.

| BOM을 가져오는 방식 | Spring Boot 3.4.4 서비스에서 선택되는 버전 |
| --- | --- |
| `io.spring.dependency-management` 플러그인 | Netty 4.1.119, Reactor 3.7.4 (Spring Boot가 정한 버전) |
| `platform(...)` | Redisson이 쓰는 Netty 모듈은 4.2.18, Reactor 3.8.5. `netty-codec-http`처럼 Redisson이 쓰지 않는 모듈은 4.1.119 |

두 방식 모두 락, Lettuce, WebClient를 함께 쓰는 서비스로 동작을 확인했습니다.
