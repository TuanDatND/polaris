package com.cloud.polaris;

import com.cloud.polaris.reconcile.config.ReconcileProperties;
import com.cloud.polaris.security.auth.config.GoogleAuthProperties;
import com.cloud.polaris.security.config.JwtProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
@EnableConfigurationProperties({
        ReconcileProperties.class,
        JwtProperties.class,
        GoogleAuthProperties.class
})
public class PolarisApplication {

    public static void main(String[] args) {
        SpringApplication.run(PolarisApplication.class, args);
    }
}
