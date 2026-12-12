package ru.yandex.practicum.gateway.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.reactive.AutoConfigureWebTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.reactive.function.server.RouterFunction;
import org.springframework.web.reactive.function.server.ServerResponse;

import static org.springframework.web.reactive.function.server.RequestPredicates.all;
import static org.springframework.web.reactive.function.server.RouterFunctions.route;

@SpringBootTest(properties = {
        "spring.config.location=classpath:api-gateway.yml",
        "spring.cloud.config.enabled=false",
        "eureka.client.enabled=false"
})
@AutoConfigureWebTestClient
class GatewaySecurityConfigTest {

    @Autowired
    private WebTestClient client;

    @ParameterizedTest
    @CsvSource({
            "GET, /api/products, anonymous, 200",
            "GET, /api/categories/4, anonymous, 200",
            "GET, /api/inventory, anonymous, 200",
            "GET, /v3/api-docs/product-service, anonymous, 200",
            "GET, /webjars/swagger-ui/index.html, anonymous, 200",
            "POST, /api/orders, anonymous, 401",
            "POST, /api/orders, ivan, 200",
            "GET, /api/orders/1, ivan, 200",
            "GET, /api/orders/by-email?email=ivan@example.com, ivan, 200",
            "GET, /api/orders, ivan, 403",
            "GET, /api/orders, anna, 200",
            "GET, /api/orders/1, anna, 200",
            "PATCH, /api/products/1, ivan, 403",
            "PATCH, /api/products/1, anna, 200",
            "POST, /api/categories, ivan, 403",
            "POST, /api/categories, anna, 200",
            "POST, /api/inventory/release, ivan, 403",
            "PUT, /api/inventory, anna, 200",
            "POST, /api/inventory/release, anna, 200",
            "GET, /unknown, anna, 403",
            "GET, /api/orders/private, anna, 403",
            "PATCH, /api/products/unknown, anna, 403",
            "DELETE, /api/orders/1, anna, 403",
            "OPTIONS, /api/orders, anonymous, 200"
    })
    void appliesAccessMatrix(String method, String path, String user, int status) {
        client.method(HttpMethod.valueOf(method)).uri(path)
                .headers(headers -> {
                    if (!"anonymous".equals(user)) {
                        headers.setBasicAuth(user, user);
                    }
                })
                .exchange()
                .expectStatus().isEqualTo(status)
                .expectHeader().doesNotExist(HttpHeaders.SET_COOKIE);
    }

    @Test
    void rejectsInvalidPassword() {
        client.post().uri("/api/orders")
                .headers(headers -> headers.setBasicAuth("ivan", "wrong"))
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void allowsPreflightFromConfiguredOrigin() {
        client.options().uri("http://localhost:8080/api/orders")
                .header(HttpHeaders.ORIGIN, "http://localhost:8443")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "Authorization")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:8443")
                .expectHeader().valueEquals(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS, "true");
    }

    @Test
    void rejectsPreflightFromUnconfiguredOrigin() {
        client.options().uri("http://localhost:8080/api/orders")
                .header(HttpHeaders.ORIGIN, "https://example.org")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                .exchange()
                .expectStatus().isForbidden();
    }

    @TestConfiguration
    static class BackendStub {

        @Bean
        RouterFunction<ServerResponse> testBackend() {
            return route(all(), request -> ServerResponse.ok().build());
        }
    }
}
