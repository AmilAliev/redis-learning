package com.techie.springbootrediscache.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.serializer.GenericJackson2JsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext;

import java.time.Duration;
import java.util.Set;

@Configuration
public class RedisConfig {

    @Bean
    public RedisCacheManager cacheManager(RedisConnectionFactory redisConnectionFactory) {
        // GenericJackson2JsonRedisSerializer stores the class name inside the JSON
        // (an "@class" field), so ANY type can be cached and deserialized back —
        // not just ProductDto like the previous Jackson2JsonRedisSerializer.
        RedisCacheConfiguration redisCacheConfiguration = RedisCacheConfiguration.defaultCacheConfig()
                .entryTtl(Duration.ofMinutes(10))
                .disableCachingNullValues()
                .serializeValuesWith(RedisSerializationContext.SerializationPair
                        .fromSerializer(new GenericJackson2JsonRedisSerializer()));

        return RedisCacheManager
                .builder(redisConnectionFactory)
                .cacheDefaults(redisCacheConfiguration)
                // Track hit/miss counts so Actuator can expose them at
                // /actuator/metrics/cache.gets
                .enableStatistics()
                // Create the cache eagerly at startup. RedisCacheManager creates caches
                // lazily by default, and Actuator/Micrometer only bind metrics to caches
                // that already exist when the context starts — without this,
                // /actuator/caches is empty and no cache.* metrics are published.
                .initialCacheNames(Set.of(CacheNames.PRODUCT_CACHE))
                .build();
    }
}
