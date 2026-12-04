package com.yubi.bondengine;

import com.yubi.bondengine.eval.Evaluator;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Entry point. Two modes share one artifact:
 * <ul>
 *   <li>{@code evaluate ...}: pure-Java evaluation run (no Spring context, starts in milliseconds)</li>
 *   <li>{@code serve} (or no args): the REST service with Swagger UI and the web UI</li>
 * </ul>
 */
@SpringBootApplication
public class BondEngineApplication {

    public static void main(String[] args) throws Exception {
        if (args.length > 0 && "evaluate".equals(args[0])) {
            Evaluator.main(args);
            return;
        }
        SpringApplication.run(BondEngineApplication.class, args);
    }
}
