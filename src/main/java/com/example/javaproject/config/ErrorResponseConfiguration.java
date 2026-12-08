package com.example.javaproject.config;

import com.example.javaproject.auth.controller.AuthExceptionHandler.ApiError;
import org.springframework.boot.web.error.ErrorAttributeOptions;
import org.springframework.boot.webmvc.error.DefaultErrorAttributes;
import org.springframework.boot.webmvc.error.ErrorAttributes;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatusCode;
import org.springframework.web.context.request.WebRequest;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Reduces Spring Boot's {@code /error} response to the standard {@code code} and {@code message}
 * fields. Errors raised inside controllers are handled earlier by {@code AuthExceptionHandler}; this
 * covers failures that never reach a controller, such as exceptions thrown by servlet filters.
 */
@Configuration(proxyBeanMethods = false)
public class ErrorResponseConfiguration {

    /**
     * Creates the configuration.
     */
    public ErrorResponseConfiguration() {
    }

    /**
     * Builds error attributes that expose only a generic code and message for the response status,
     * never the path, timestamp, exception class or stack trace.
     *
     * @return the error attributes used by the {@code /error} endpoint
     */
    @Bean
    ErrorAttributes errorAttributes() {
        return new DefaultErrorAttributes() {
            @Override
            public Map<String, Object> getErrorAttributes(WebRequest webRequest, ErrorAttributeOptions options) {
                Object status = super.getErrorAttributes(webRequest, ErrorAttributeOptions.defaults()).get("status");
                int statusCode = status instanceof Integer value ? value : 500;
                ApiError error = ApiError.forStatus(HttpStatusCode.valueOf(statusCode));
                Map<String, Object> attributes = new LinkedHashMap<>();
                attributes.put("code", error.code());
                attributes.put("message", error.message());
                return attributes;
            }
        };
    }
}
