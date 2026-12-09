package io.github.rlagnlfo1004.distributedlock;

/** 락 안에서 실행할 작업. AOP 의 proceed() 를 그대로 넘길 수 있도록 Throwable 을 던질 수 있게 했다. */
@FunctionalInterface
public interface LockAction<T> {

    T run() throws Throwable;
}
