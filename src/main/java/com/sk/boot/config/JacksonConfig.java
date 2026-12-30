package com.sk.boot.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.cfg.DateTimeFeature;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.module.SimpleModule;
import tools.jackson.databind.ser.std.ToStringSerializer;

import java.math.BigInteger;
import java.text.SimpleDateFormat;
import java.util.TimeZone;

/**
 * Jackson 全局序列化配置
 *
 * <p>本项目的统一序列化策略：
 * <br>- 统一时区 GMT+8 统一日期格式 yyyy-MM-dd HH:mm:ss
 * <br>- Long/BigInteger 序列化为字符串，避免前端JS精度丢失（雪花ID为19位，超出JS安全整数范围2^53-1）
 * <br>- 禁用 WRITE_DATES_AS_TIMESTAMPS，避免日期输出为时间戳</p>
 */
@Configuration
public class JacksonConfig {

    @Bean
    public JsonMapper objectMapper() {
        SimpleModule longToStringModule = new SimpleModule();
        longToStringModule.addSerializer(Long.class, ToStringSerializer.instance);
        longToStringModule.addSerializer(Long.TYPE, ToStringSerializer.instance);
        longToStringModule.addSerializer(BigInteger.class, ToStringSerializer.instance);

        return JsonMapper.builder()
                .disable(DateTimeFeature.WRITE_DATES_AS_TIMESTAMPS)
                .defaultDateFormat(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss"))
                .defaultTimeZone(TimeZone.getTimeZone("GMT+8"))
                .addModule(longToStringModule)
                .build();
    }

}
