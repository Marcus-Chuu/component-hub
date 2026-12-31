package com.company.componenthub.ai.application;

import lombok.Getter;
import lombok.Setter;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;

/** 可选演示生成策略，生成失败时保留源码预览。纯访问器自动生成，所有时限规范化显式保留。 */
@Component
@ConfigurationProperties(prefix = "component-hub.preview.demo")
@Getter
@Setter
public class PreviewDemoProperties {
    private boolean enabled = true;
    private String model = "";
    private Duration timeout = Duration.ofSeconds(30);
    private Duration validationTimeout = Duration.ofSeconds(60);

    /** 校验时限缺省一分钟，最大五分钟，避免配置零值或负值使校验失控。 */
    public void setValidationTimeout(Duration value) {
        validationTimeout = value == null || value.isNegative() || value.isZero() ? Duration.ofSeconds(60)
                : value.compareTo(Duration.ofMinutes(5)) > 0 ? Duration.ofMinutes(5) : value;
    }

    /** 空模型表示使用默认模型，清除配置值的首尾空白。 */
    public void setModel(String model) { this.model = model == null ? "" : model.trim(); }

    /** 保留旧网关演示生成的三十秒默认值和一分钟上限。 */
    public void setTimeout(Duration timeout) {
        this.timeout = timeout == null || timeout.isNegative() || timeout.isZero() ? Duration.ofSeconds(30)
                : timeout.compareTo(Duration.ofSeconds(60)) > 0 ? Duration.ofSeconds(60) : timeout;
    }
}
