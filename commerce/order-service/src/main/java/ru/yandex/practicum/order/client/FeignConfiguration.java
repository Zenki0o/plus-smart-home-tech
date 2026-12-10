package ru.yandex.practicum.order.client;

import feign.RequestInterceptor;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.UUID;

@Configuration(proxyBeanMethods = false)
public class FeignConfiguration {

    static final String REQUEST_ID_HEADER = "X-Request-Id";

    @Bean
    RequestInterceptor sourceServiceHeader() {
        return request -> request.header("X-Source-Service", "order-service");
    }

    @Bean
    RequestInterceptor requestIdHeader() {
        return request -> request.header(REQUEST_ID_HEADER, currentRequestId());
    }

    private static String currentRequestId() {
        ServletRequestAttributes attributes =
                (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (attributes == null) {
            return UUID.randomUUID().toString();
        }
        HttpServletRequest incoming = attributes.getRequest();
        String requestId = incoming.getHeader(REQUEST_ID_HEADER);
        if (requestId == null || requestId.isBlank()) {
            return UUID.randomUUID().toString();
        }
        return requestId;
    }
}
