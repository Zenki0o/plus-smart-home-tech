package ru.yandex.practicum.order.client;

import feign.FeignException.FeignClientException;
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

    /**
     * 4xx от соседнего сервиса — это бизнес-ответ. Его нельзя превращать в техническую деградацию,
     * иначе fallback сохранит заказ, который склад или каталог уже отклонили.
     */
    static void checkBusinessError(Throwable cause) {
        Throwable current = cause;
        for (int depth = 0; current != null && depth < 8; depth++) {
            if (current instanceof FeignClientException rejection) {
                throw rejection;
            }
            current = current.getCause();
        }
    }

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
