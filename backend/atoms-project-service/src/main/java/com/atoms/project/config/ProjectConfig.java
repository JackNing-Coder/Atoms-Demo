package com.atoms.project.config;

import com.atoms.common.client.BuilderInternalClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ProjectConfig {

    @Bean
    public BuilderInternalClient builderInternalClient(
            @Value("${atoms.builder-url:http://localhost:8083}") String builderUrl) {
        return new BuilderInternalClient(builderUrl, 3000, 10000);
    }
}
