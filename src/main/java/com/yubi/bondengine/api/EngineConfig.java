package com.yubi.bondengine.api;

import com.yubi.bondengine.batch.BatchPricer;
import com.yubi.bondengine.core.pricing.BondPricer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Wires the framework-free pricing core into Spring as singletons (both are thread-safe). */
@Configuration
public class EngineConfig {

    @Bean
    public BondPricer bondPricer(@Value("${engine.schedule-cache-limit:200000}") int cacheLimit) {
        return new BondPricer(cacheLimit);
    }

    @Bean(destroyMethod = "close")
    public BatchPricer batchPricer(BondPricer pricer, @Value("${engine.batch-threads:0}") int threads) {
        int n = threads > 0 ? threads : Runtime.getRuntime().availableProcessors();
        return new BatchPricer(pricer, n);
    }
}
