package io.github.rlagnlfo1004.distributedlock.aop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Method;
import org.junit.jupiter.api.Test;

class LockKeyResolverTest {

    private final LockKeyResolver resolver = new LockKeyResolver();

    record PayRequest(Long memberId, String couponCode) {
    }

    static class Sample {

        void pay(Long orderId, PayRequest request) {
        }
    }

    private final Method pay = method();

    @Test
    void 파라미터_이름으로_값을_꺼낸다() {
        assertThat(resolve("#orderId", 42L, null)).isEqualTo("42");
    }

    @Test
    void 객체의_필드를_꺼내거나_값을_이어_붙일_수_있다() {
        PayRequest request = new PayRequest(7L, "WELCOME");
        assertThat(resolve("#request.memberId", 42L, request)).isEqualTo("7");
        assertThat(resolve("#request.couponCode + ':' + #orderId", 42L, request)).isEqualTo("WELCOME:42");
    }

    @Test
    void 결과가_null_이면_예외를_던진다() {
        assertThatThrownBy(() -> resolve("#orderId", null, null)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Sample.pay");
    }

    @Test
    void 없는_파라미터_이름을_쓰면_예외를_던진다() {
        assertThatThrownBy(() -> resolve("#orderNo", 42L, null)).isInstanceOf(IllegalArgumentException.class);
    }

    private String resolve(String expression, Long orderId, PayRequest request) {
        return resolver.resolve(expression, pay, new Object[] { orderId, request }, new Sample());
    }

    private static Method method() {
        try {
            return Sample.class.getDeclaredMethod("pay", Long.class, PayRequest.class);
        } catch (NoSuchMethodException e) {
            throw new IllegalStateException(e);
        }
    }
}
