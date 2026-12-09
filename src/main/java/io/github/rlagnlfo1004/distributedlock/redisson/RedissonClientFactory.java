package io.github.rlagnlfo1004.distributedlock.redisson;

import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;
import org.redisson.config.SingleServerConfig;
import org.springframework.core.env.Environment;
import org.springframework.util.StringUtils;

/**
 * 서비스가 RedissonClient 빈을 등록하지 않았을 때, 서비스가 이미 쓰고 있는 spring.data.redis.* 설정으로 단일 서버용 클라이언트를
 * 만든다. 클러스터나 센티널을 쓰는 서비스는 RedissonClient 빈을 직접 등록한다.
 */
public final class RedissonClientFactory {

    private RedissonClientFactory() {
    }

    public static RedissonClient create(Environment env) {
        Config config = new Config();
        // 시작할 때 Redis 에 연결하지 않는다. Redis 가 잠깐 내려가 있어도 서비스는 뜨고, 락을 쓰는 호출만 실패한다.
        config.setLazyInitialization(true);
        SingleServerConfig server = config.useSingleServer().setAddress(address(env));
        server.setDatabase(env.getProperty("spring.data.redis.database", Integer.class, 0));
        String username = env.getProperty("spring.data.redis.username");
        String password = env.getProperty("spring.data.redis.password");
        if (StringUtils.hasText(username)) {
            config.setUsername(username);
        }
        if (StringUtils.hasText(password)) {
            config.setPassword(password);
        }
        return Redisson.create(config);
    }

    static String address(Environment env) {
        String url = env.getProperty("spring.data.redis.url");
        if (StringUtils.hasText(url)) {
            return url;
        }
        boolean ssl = env.getProperty("spring.data.redis.ssl.enabled", Boolean.class, false);
        String host = env.getProperty("spring.data.redis.host", "localhost");
        int port = env.getProperty("spring.data.redis.port", Integer.class, 6379);
        return (ssl ? "rediss://" : "redis://") + host + ":" + port;
    }
}
