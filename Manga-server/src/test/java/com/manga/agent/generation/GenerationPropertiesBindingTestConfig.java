package com.manga.agent.generation;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** 仅用于测试 GenerationProperties 配置项绑定的最小配置类。 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(GenerationProperties.class)
class GenerationPropertiesBindingTestConfig {
}
