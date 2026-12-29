package com.incidenthelper.monitor.agent;

import com.incidenthelper.monitor.MonitorProperties;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.JsonNode;

/** Calls xAI's Responses API. */
@Component
public class GrokClient {

    private static final Logger log = LoggerFactory.getLogger(GrokClient.class);
    private static final int ATTEMPTS = 3;

    private final String apiKey;
    private final RestClient http;
    Duration retryDelay = Duration.ofSeconds(3); // shortened in tests

    public GrokClient(MonitorProperties properties) {
        this.apiKey = properties.agent().apiKey();
        var requestFactory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(10))
                .build());
        requestFactory.setReadTimeout(Duration.ofMinutes(10)); // reasoning can take minutes
        this.http = RestClient.builder().baseUrl(properties.agent().baseUrl()).requestFactory(requestFactory).build();
    }

    /** Fails before sending anything when there is no key. Busy and server errors are retried. */
    JsonNode respond(Map<String, Object> request) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException("No API key. Set XAI_API_KEY and restart");
        }
        for (int attempt = 1; ; attempt++) {
            try {
                return http.post().uri("/responses")
                        .headers(headers -> headers.setBearerAuth(apiKey.strip()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(request)
                        .retrieve()
                        .body(JsonNode.class);
            } catch (HttpClientErrorException.Unauthorized | HttpClientErrorException.Forbidden e) {
                throw new IllegalStateException("xAI did not accept the API key. Check XAI_API_KEY and restart", e);
            } catch (HttpClientErrorException.TooManyRequests | HttpServerErrorException | ResourceAccessException e) {
                if (attempt == ATTEMPTS) {
                    throw e;
                }
                log.warn("Grok request failed, trying again: {}", e.getMessage());
                pause(retryDelay.multipliedBy(attempt), e);
            }
        }
    }

    private static void pause(Duration delay, RestClientException cause) {
        try {
            Thread.sleep(delay);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw cause;
        }
    }
}
