package io.github.rlagnlfo1004.distributedlock.aop;

import org.springframework.aop.config.AopConfigUtils;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.context.EnvironmentAware;
import org.springframework.context.annotation.ImportBeanDefinitionRegistrar;
import org.springframework.core.env.Environment;
import org.springframework.core.type.AnnotationMetadata;

/**
 * 어드바이저를 빈에 적용해 프록시를 만드는 후처리기(auto proxy creator)를 등록한다. &#64;EnableTransactionManagement 가 쓰는
 * 것과 같은 방법이다. 서비스에 AspectJ(spring-boot-starter-aspectj)가 없어도 애노테이션이 동작하게 하려고 직접 등록한다. 이미
 * 등록돼 있으면 그대로 둔다.
 */
public class LockAutoProxyRegistrar implements ImportBeanDefinitionRegistrar, EnvironmentAware {

    private Environment environment;

    @Override
    public void setEnvironment(Environment environment) {
        this.environment = environment;
    }

    @Override
    public void registerBeanDefinitions(AnnotationMetadata metadata, BeanDefinitionRegistry registry) {
        AopConfigUtils.registerAutoProxyCreatorIfNecessary(registry);
        // 스프링 부트의 기본값과 같게 클래스 기반(CGLIB) 프록시를 쓴다. 인터페이스 없이 클래스로 주입받는 빈이 깨지지 않는다.
        if (environment.getProperty("spring.aop.proxy-target-class", Boolean.class, true)) {
            AopConfigUtils.forceAutoProxyCreatorToUseClassProxying(registry);
        }
    }
}
