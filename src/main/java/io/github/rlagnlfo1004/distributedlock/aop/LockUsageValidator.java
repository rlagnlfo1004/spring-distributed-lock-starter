package io.github.rlagnlfo1004.distributedlock.aop;

import io.github.rlagnlfo1004.distributedlock.DistributedLock;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.expression.ParseException;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.util.ReflectionUtils;

/**
 * 애노테이션을 붙였는데 락이 걸리지 않는 코드를 시작할 때 찾아낸다.
 *
 * 프록시는 대상 클래스를 상속해서 만들기 때문에 private, static, final 메서드는 가로채지 못한다. 이런 메서드에 붙은
 * &#64;DistributedLock 은 아무 일도 하지 않으면서 락이 걸린 것처럼 보이므로, 운영에 나가기 전에 WARN 로그로 알린다. key 의 SpEL
 * 식이 문법에 맞지 않으면 첫 호출이 아니라 시작할 때 실패시킨다.
 *
 * 같은 클래스 안에서 this 로 부르는 자기 호출은 코드를 실행해 봐야 알 수 있어서 여기서 찾지 못한다.
 */
public class LockUsageValidator implements BeanPostProcessor {

    private static final Logger log = LoggerFactory.getLogger(LockUsageValidator.class);

    private final SpelExpressionParser parser = new SpelExpressionParser();

    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) {
        Class<?> type = AopUtils.getTargetClass(bean);
        String name = type.getName();
        if (name.startsWith("java.") || name.startsWith("org.springframework.")) {
            return bean;
        }
        ReflectionUtils.doWithMethods(type, method -> validate(type, method),
                method -> !method.isSynthetic() && !method.isBridge()
                        && AnnotatedElementUtils.hasAnnotation(method, DistributedLock.class));
        return bean;
    }

    private void validate(Class<?> type, Method method) {
        String where = type.getSimpleName() + "." + method.getName();
        DistributedLock annotation = AnnotatedElementUtils.findMergedAnnotation(method, DistributedLock.class);
        try {
            parser.parseExpression(annotation.key());
        } catch (ParseException e) {
            throw new IllegalStateException(
                    "@DistributedLock 의 key '" + annotation.key() + "' 가 SpEL 문법에 맞지 않습니다: " + where, e);
        }
        int modifiers = method.getModifiers();
        String reason = Modifier.isPrivate(modifiers) ? "private"
                : Modifier.isStatic(modifiers) ? "static" : Modifier.isFinal(modifiers) ? "final" : null;
        if (reason != null) {
            log.warn("distributed_lock_not_applied method={} reason={} : 프록시가 가로챌 수 없는 메서드라서 락이 걸리지 "
                    + "않습니다. 메서드를 public 으로 바꾸거나 LockExecutor 를 직접 씁니다.", where, reason);
        }
    }
}
