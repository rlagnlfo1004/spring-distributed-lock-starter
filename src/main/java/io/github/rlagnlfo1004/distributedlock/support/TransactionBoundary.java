package io.github.rlagnlfo1004.distributedlock.support;

import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.ClassUtils;

/**
 * 락을 잡는 시점에 이미 열려 있는 트랜잭션을 다룬다. spring-tx 가 없는 서비스에서도 클래스 로딩이 실패하지 않도록, 트랜잭션
 * 클래스를 건드리는 코드를 안쪽 클래스에 가둬 두었다.
 */
public final class TransactionBoundary {

    private static final boolean TX_PRESENT = ClassUtils.isPresent(
            "org.springframework.transaction.support.TransactionSynchronizationManager",
            TransactionBoundary.class.getClassLoader());

    private TransactionBoundary() {
    }

    /** 지금 스레드에 실제 트랜잭션이 열려 있는지 본다. */
    public static boolean isTransactionActive() {
        return TX_PRESENT && Tx.isActive();
    }

    /** 지금 트랜잭션이 커밋되거나 롤백된 뒤에 task 를 실행하도록 등록한다. */
    public static void afterCompletion(Runnable task) {
        Tx.afterCompletion(task);
    }

    private static final class Tx {

        static boolean isActive() {
            return TransactionSynchronizationManager.isSynchronizationActive()
                    && TransactionSynchronizationManager.isActualTransactionActive();
        }

        static void afterCompletion(Runnable task) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    task.run();
                }
            });
        }
    }
}
