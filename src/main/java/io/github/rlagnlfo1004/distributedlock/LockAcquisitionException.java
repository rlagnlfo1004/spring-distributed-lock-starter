package io.github.rlagnlfo1004.distributedlock;

/**
 * 락을 잡지 못해서 메서드를 실행하지 않았을 때 던진다. 이 예외가 나면 보호하려던 코드는 한 줄도 실행되지 않은 상태다.
 */
public class LockAcquisitionException extends RuntimeException {

    public enum Reason {
        /** waitTime 안에 락을 잡지 못했다. 다른 호출이 락을 잡고 있다. */
        TIMEOUT,
        /** 기다리는 동안 스레드가 인터럽트됐다. 인터럽트 상태는 다시 세워 둔다. */
        INTERRUPTED,
        /** Redis 에 연결하지 못했거나 명령이 실패했다. 락 없이 실행하지 않는다. */
        REDIS_ERROR
    }

    private final String lockName;
    private final Reason reason;

    public LockAcquisitionException(String lockName, Reason reason, String message, Throwable cause) {
        super(message, cause);
        this.lockName = lockName;
        this.reason = reason;
    }

    public String getLockName() {
        return lockName;
    }

    public Reason getReason() {
        return reason;
    }
}
