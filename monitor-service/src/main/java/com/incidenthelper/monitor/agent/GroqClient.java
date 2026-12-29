package com.incidenthelper.monitor.agent;

import com.incidenthelper.monitor.MonitorProperties;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.JsonNode;

/** Calls Groq's Responses API, waiting whenever the per-minute limit is reached. */
@Component
public class GroqClient {

    private static final Logger log = LoggerFactory.getLogger(GroqClient.class);
    private static final int ATTEMPTS = 5;
    private static final Duration LONGEST_WAIT = Duration.ofMinutes(3);
    private static final Duration LONGEST_TOTAL_WAIT = Duration.ofMinutes(10);

    private final String apiKey;
    private final RestClient http;
    Duration retryDelay = Duration.ofSeconds(15); // shortened in tests

    public GroqClient(MonitorProperties properties) {
        this.apiKey = properties.agent().apiKey();
        var requestFactory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(10))
                .build());
        requestFactory.setReadTimeout(Duration.ofMinutes(3));
        this.http = RestClient.builder().baseUrl(properties.agent().baseUrl()).requestFactory(requestFactory).build();
    }

    /** Fails before sending anything when there is no key. */
    JsonNode respond(Map<String, Object> request) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException("No API key. Set GROQ_API_KEY and restart");
        }
        Duration waited = Duration.ZERO;
        for (int attempt = 1; ; attempt++) {
            Duration wait = retryDelay.multipliedBy(attempt);
            RestClientException problem;
            try {
                return http.post().uri("/responses")
                        .headers(headers -> headers.setBearerAuth(apiKey.strip()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(request)
                        .retrieve()
                        .body(JsonNode.class);
            } catch (HttpClientErrorException.Unauthorized | HttpClientErrorException.Forbidden e) {
                throw new IllegalStateException("Groq did not accept the API key. Check GROQ_API_KEY and restart", e);
            } catch (HttpClientErrorException.TooManyRequests e) {
                wait = retryAfter(e, wait);
                waited = waited.plus(wait);
                if (wait.compareTo(LONGEST_WAIT) > 0 || waited.compareTo(LONGEST_TOTAL_WAIT) > 0) {
                    throw new IllegalStateException("Groq's usage limit is reached. Try again in "
                            + Math.max(1, wait.toMinutes()) + " minutes", e);
                }
                log.info("Groq's per-minute limit is used up, continuing in {} s", wait.toSeconds());
                pause(wait, e);
                attempt--; // waiting for the limit is normal, not a failed attempt
                continue;
            } catch (HttpClientErrorException.BadRequest e) {
                if (!e.getResponseBodyAsString().contains("tool_use_failed")) { // the model wrote an invalid call
                    throw e;
                }
                problem = e;
            } catch (HttpServerErrorException | ResourceAccessException e) {
                problem = e;
            }
            if (attempt == ATTEMPTS) {
                throw problem;
            }
            log.warn("Groq request failed, trying again in {} s: {}", wait.toSeconds(), problem.getMessage());
            pause(wait, problem);
        }
    }

    private static Duration retryAfter(HttpClientErrorException e, Duration otherwise) {
        HttpHeaders headers = e.getResponseHeaders();
        String seconds = headers == null ? null : headers.getFirst(HttpHeaders.RETRY_AFTER);
        try {
            return seconds == null ? otherwise : Duration.ofSeconds((long) Math.ceil(Double.parseDouble(seconds)));
        } catch (NumberFormatException notSeconds) {
            return otherwise;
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
