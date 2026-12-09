package io.github.rlagnlfo1004.distributedlock.aop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.github.rlagnlfo1004.distributedlock.DistributedLock;
import io.github.rlagnlfo1004.distributedlock.DistributedLockAutoConfiguration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 이 스타터에서 가장 중요한 순서를 검증한다: 락 획득 → 트랜잭션 시작 → 커밋 → 락 해제. DB 없이 순서만 보려고, 호출을 기록하는
 * 트랜잭션 매니저와 락을 쓴다.
 */
class TransactionOrderTest {

    private static final List<String> EVENTS = new CopyOnWriteArrayList<>();

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(DistributedLockAutoConfiguration.class))
            .withUserConfiguration(TestConfig.class);

    @Test
    void 락은_트랜잭션보다_먼저_잡고_커밋이_끝난_뒤에_푼다() {
        runner.run(context -> {
            EVENTS.clear();

            context.getBean(StockService.class).decrease(1L);

            assertThat(EVENTS).containsExactly("lock lock:stock:1", "begin", "work", "commit", "unlock");
        });
    }

    @Test
    void 작업이_실패하면_롤백이_끝난_뒤에_락을_푼다() {
        runner.run(context -> {
            EVENTS.clear();

            assertThatThrownBy(() -> context.getBean(StockService.class).fail(1L))
                    .isInstanceOf(IllegalStateException.class);

            assertThat(EVENTS).containsExactly("lock lock:stock:1", "begin", "rollback", "unlock");
        });
    }

    @Test
    void release_after_completion_이면_바깥_트랜잭션이_커밋된_뒤에_락을_푼다() {
        runner.withPropertyValues("platform.distributed-lock.outer-transaction=release-after-completion").run(context -> {
            EVENTS.clear();
            TransactionTemplate outer = new TransactionTemplate(context.getBean(PlatformTransactionManager.class));

            outer.executeWithoutResult(status -> {
                context.getBean(StockService.class).decrease(1L);
                EVENTS.add("outer work");
            });

            assertThat(EVENTS).containsExactly("begin", "lock lock:stock:1", "work", "outer work", "commit", "unlock");
        });
    }

    @Test
    void 기본값은_바깥_트랜잭션_안에서_락을_잡지_않고_예외를_던진다() {
        runner.run(context -> {
            EVENTS.clear();
            TransactionTemplate outer = new TransactionTemplate(context.getBean(PlatformTransactionManager.class));

            assertThatThrownBy(() -> outer
                    .executeWithoutResult(status -> context.getBean(StockService.class).decrease(1L)))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("트랜잭션 바깥");

            assertThat(EVENTS).containsExactly("begin", "rollback");
        });
    }

    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement
    static class TestConfig {

        @Bean
        RedissonClient redissonClient() throws InterruptedException {
            RedissonClient client = mock(RedissonClient.class);
            when(client.getLock(anyString())).thenAnswer(invocation -> {
                String name = invocation.getArgument(0);
                RLock lock = mock(RLock.class);
                when(lock.tryLock(anyLong(), any())).thenAnswer(i -> {
                    EVENTS.add("lock " + name);
                    return true;
                });
                doAnswer(i -> EVENTS.add("unlock")).when(lock).unlock();
                return lock;
            });
            return client;
        }

        @Bean
        PlatformTransactionManager transactionManager() {
            return new RecordingTransactionManager();
        }

        @Bean
        StockService stockService() {
            return new StockService();
        }
    }

    static class StockService {

        @DistributedLock(name = "stock", key = "#productId")
        @Transactional
        public void decrease(Long productId) {
            EVENTS.add("work");
        }

        @DistributedLock(name = "stock", key = "#productId")
        @Transactional
        public void fail(Long productId) {
            throw new IllegalStateException("재고 부족");
        }
    }

    static class RecordingTransactionManager extends AbstractPlatformTransactionManager {

        private static final ThreadLocal<Object> CURRENT = new ThreadLocal<>();

        @Override
        protected Object doGetTransaction() {
            return CURRENT.get() != null ? CURRENT.get() : new Object();
        }

        @Override
        protected boolean isExistingTransaction(Object transaction) {
            return CURRENT.get() == transaction;
        }

        @Override
        protected void doBegin(Object transaction, TransactionDefinition definition) {
            CURRENT.set(transaction);
            EVENTS.add("begin");
        }

        @Override
        protected void doCommit(DefaultTransactionStatus status) {
            EVENTS.add("commit");
        }

        @Override
        protected void doRollback(DefaultTransactionStatus status) {
            EVENTS.add("rollback");
        }

        @Override
        protected void doCleanupAfterCompletion(Object transaction) {
            CURRENT.remove();
        }
    }
}
