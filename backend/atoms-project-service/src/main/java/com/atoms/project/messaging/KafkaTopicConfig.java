package com.atoms.project.messaging;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

/**
 * 单分区 topic 保证构建任务按顺序消费与事件顺序。
 */
@Configuration
public class KafkaTopicConfig {

    @Bean
    public NewTopic buildRequestTopic() {
        return TopicBuilder.name("atoms.build.request").partitions(1).replicas(1).build();
    }

    @Bean
    public NewTopic buildResultTopic() {
        return TopicBuilder.name("atoms.build.result").partitions(1).replicas(1).build();
    }

    @Bean
    public NewTopic usageEventTopic() {
        return TopicBuilder.name("atoms.usage.event").partitions(1).replicas(1).build();
    }
}
