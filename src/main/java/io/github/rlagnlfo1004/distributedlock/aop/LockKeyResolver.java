package io.github.rlagnlfo1004.distributedlock.aop;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.context.expression.MethodBasedEvaluationContext;
import org.springframework.core.DefaultParameterNameDiscoverer;
import org.springframework.core.ParameterNameDiscoverer;
import org.springframework.expression.Expression;
import org.springframework.expression.ExpressionParser;
import org.springframework.expression.spel.standard.SpelExpressionParser;

/**
 * 애노테이션의 key 에 적힌 SpEL 식을 메서드 인자로 계산한다. 식은 한 번만 파싱해서 캐시한다. 락 메서드는 자주 불리고 식은
 * 바뀌지 않기 때문이다.
 */
public class LockKeyResolver {

    private final ExpressionParser parser = new SpelExpressionParser();
    private final ParameterNameDiscoverer parameterNames = new DefaultParameterNameDiscoverer();
    private final Map<String, Expression> expressions = new ConcurrentHashMap<>();

    public String resolve(String expression, Method method, Object[] arguments, Object target) {
        Expression parsed = expressions.computeIfAbsent(expression, parser::parseExpression);
        MethodBasedEvaluationContext context = new MethodBasedEvaluationContext(target, method, arguments,
                parameterNames);
        Object value = parsed.getValue(context);
        if (value == null || value.toString().isBlank()) {
            throw new IllegalArgumentException("분산락 key '" + expression + "' 의 계산 결과가 비어 있습니다: "
                    + method.getDeclaringClass().getSimpleName() + "." + method.getName()
                    + ". 파라미터 이름이 맞는지, -parameters 옵션으로 컴파일했는지 확인합니다.");
        }
        return value.toString();
    }
}
