package com.huynqb.laundrylocker.assistant.data;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.loadbalancer.LoadBalancerClient;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;

/// Chọn một instance qua Spring Cloud LoadBalancer (Eureka) rồi gọi bằng RestClient riêng có hạn chờ ngắn.
/// Không khai báo bean `RestClient.Builder` `@LoadBalanced`: VoyageEmbeddingProvider dùng builder mặc định
/// để gọi API bên ngoài.
@Component
class DiscoveryServiceCaller implements ServiceCaller {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(1);
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(5);

    private final ObjectProvider<LoadBalancerClient> loadBalancer;
    private final RestClient http;

    /// `ObjectProvider`: thiếu LoadBalancer (test tắt discovery) thì service vẫn chạy, chỉ công cụ báo lỗi.
    DiscoveryServiceCaller(ObjectProvider<LoadBalancerClient> loadBalancer) {
        this.loadBalancer = loadBalancer;
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build());
        factory.setReadTimeout(READ_TIMEOUT);
        this.http = RestClient.builder().requestFactory(factory).build();
    }

    @Override
    public String get(String service, String path, MultiValueMap<String, String> query, Map<String, String> headers) {
        LoadBalancerClient client = loadBalancer.getIfAvailable();
        ServiceInstance instance = client == null ? null : client.choose(service);
        if (instance == null) {
            throw new ServiceCallException(0, null, new IllegalStateException("No instance of " + service));
        }
        URI uri = UriComponentsBuilder.fromUri(instance.getUri())
                .path(path)
                .queryParams(query)
                .encode()
                .build()
                .toUri();
        try {
            return http.get().uri(uri).headers(h -> headers.forEach(h::set)).retrieve().body(String.class);
        } catch (RestClientResponseException ex) {
            throw new ServiceCallException(ex.getStatusCode().value(), ex.getResponseBodyAsString(), ex);
        } catch (RestClientException ex) {
            throw new ServiceCallException(0, null, ex);
        }
    }
}
