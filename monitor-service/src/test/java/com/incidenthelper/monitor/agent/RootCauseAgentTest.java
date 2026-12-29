package com.incidenthelper.monitor.agent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.incidenthelper.monitor.MonitorProperties;
import com.incidenthelper.monitor.incident.Incident;
import com.incidenthelper.monitor.incident.RootCauseReport;
import com.incidenthelper.monitor.log.LogEntry;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

/** Runs the agent against a stand-in for the Grok API that replays scripted answers. */
class RootCauseAgentTest {

    private static final String REPORT = """
            {"title":"Database was down","rootCause":"Nothing listened on port 1521","category":"INFRASTRUCTURE",
             "confidence":"HIGH","impact":"Logins fail","evidence":["shop/src/Shop.java:2"],"suggestedFix":"Start it"}""";

    @TempDir
    Path root;
    HttpServer api;
    int failures;
    final Deque<String> answers = new ArrayDeque<>();
    final List<String> requests = new ArrayList<>();
    RootCauseAgent agent;

    @BeforeEach
    void setUp() throws IOException {
        write("shop/src/Shop.java", "class Shop {\n    String password = request.password();\n    String apiKey = \"abc123\";\n}\n");
        write("shop/config.yml", "url: jdbc:x\npassword: ${DB_PASSWORD:hunter2}\nsecret-token: hunter3\n");
        write("shop/.env", "KEY=hunter4");
        write("shop/target/Shop.txt", "compiled");
        write("outside.txt", "private");
        write("LOGS/shop.log", "2026-01-01T10:00:00.000Z  WARN 1 --- [shop] [main] c.S : pool empty password=hunter5\n");

        api = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        api.createContext("/", exchange -> {
            requests.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            boolean busy = failures-- > 0;
            byte[] body = (busy || answers.isEmpty() ? "{}" : answers.removeFirst()).getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("content-type", "application/json");
            exchange.sendResponseHeaders(busy ? 503 : body.length == 2 ? 401 : 200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        api.start();

        agent = agent("test-key");
    }

    private RootCauseAgent agent(String key) throws IOException {
        MonitorProperties properties = new MonitorProperties(root.toString(), "reports", false, "com.app",
                List.of(new MonitorProperties.Service("shop", "LOGS/shop.log", "shop")), List.of(),
                new MonitorProperties.Agent("http://127.0.0.1:" + api.getAddress().getPort() + "/v1", key, "grok-4.7", "high",
                        5, 10, Duration.ofHours(1)));
        GrokClient grok = new GrokClient(properties);
        grok.retryDelay = Duration.ofMillis(1);
        return new RootCauseAgent(properties, new InvestigationTools(properties), grok, JsonMapper.builder().build());
    }

    @AfterEach
    void stopApi() {
        api.stop(0);
    }

    @Test
    void investigatesThenReports() {
        toolCalls(call("list_files", "{\"path\":\"shop\"}"),
                call("read_file", "{\"path\":\"shop/config.yml\",\"startLine\":1,\"endLine\":50}"),
                call("read_file", "{\"path\":\"shop/src/Shop.java\",\"startLine\":1,\"endLine\":50}"),
                call("search_code", "{\"text\":\"class shop\",\"path\":\"shop\"}"),
                call("search_logs", "{\"service\":\"shop\",\"text\":\"WARN\"}"));
        toolCalls(call("submit_report", REPORT));

        RootCauseReport report = agent.analyze(incident());

        assertThat(report.category()).isEqualTo(RootCauseReport.Category.INFRASTRUCTURE);
        assertThat(report.confidence()).isEqualTo(RootCauseReport.Confidence.HIGH);
        assertThat(report.evidence()).containsExactly("shop/src/Shop.java:2");
        assertThat(report.inputTokens()).isEqualTo(20);
        assertThat(requests).hasSize(2);
        assertThat(requests.getFirst()).contains("grok-4.7", "\"store\":false", "Cannot connect", "\"submit_report\"", "\"list_files\"");
        assertThat(requests.getLast())
                .contains("opaque-reasoning", "shop/config.yml", "${DB_PASSWORD:[MASKED]}", "request.password()", "Shop.java:1: class Shop", "pool empty")
                .doesNotContain("hunter", "abc123", "target/Shop.txt", ".env", "Error: ");
    }

    @Test
    void cannotReadOutsideTheConfiguredFolders() {
        toolCalls(call("read_file", "{\"path\":\"outside.txt\",\"startLine\":1,\"endLine\":5}"),
                call("read_file", "{\"path\":\"shop/../outside.txt\",\"startLine\":1,\"endLine\":5}"),
                call("read_file", "{\"path\":\"shop/.env\",\"startLine\":1,\"endLine\":5}"),
                call("list_files", "{\"path\":\"\"}"));
        toolCalls(call("submit_report", REPORT));

        agent.analyze(incident());

        assertThat(requests.getLast()).doesNotContain("private", "hunter4");
        assertThat(requests.getLast().split("\"Error: ", -1)).hasSize(5);
    }

    @Test
    void asksForTheReportWhenGrokForgetsIt() {
        answers.add(response("completed", "{\"type\":\"message\",\"role\":\"assistant\",\"content\":[{\"type\":\"output_text\",\"text\":\"The database.\"}]}"));
        toolCalls(call("submit_report", REPORT));

        assertThat(agent.analyze(incident()).title()).isEqualTo("Database was down");
    }

    @Test
    void stopsAtTheTurnLimitAndWhenCutOff() {
        for (int i = 0; i < 5; i++) {
            toolCalls(call("list_files", "{\"path\":\"shop\"}"));
        }
        assertThatThrownBy(() -> agent.analyze(incident())).hasMessageContaining("No report after 5 turns");
        assertThat(requests.getLast()).contains("Call submit_report now");

        answers.add(response("incomplete", ""));
        assertThatThrownBy(() -> agent.analyze(incident())).hasMessageContaining("incomplete");
    }

    @Test
    void sendsNothingWithoutAKeyAndExplainsARejectedOne() throws IOException {
        assertThatThrownBy(() -> agent("").analyze(incident())).hasMessageContaining("Set XAI_API_KEY");
        assertThat(requests).isEmpty();
        assertThatThrownBy(() -> agent.analyze(incident())).hasMessageContaining("did not accept the API key");
    }

    @Test
    void retriesWhenBusyAndAsksAgainForAnIncompleteReport() {
        failures = 2;
        toolCalls(call("submit_report", "{\"title\":\"only a title\"}"));
        toolCalls(call("submit_report", REPORT));

        assertThat(agent.analyze(incident()).title()).isEqualTo("Database was down");
        assertThat(requests).hasSize(4);
        assertThat(requests.getLast()).contains("Every field of submit_report is required");
    }

    @Test
    void masksCommonSecretForms() {
        assertThat(SecretMasker.mask("""
                sqlplus -s appuser/hunter1@//localhost:1521/X
                X-Api-Key: hunter2
                {"password": "hunter3"}
                postgres://bob:hunter4@db/x
                <password>hunter5</password>
                Authorization: Bearer hunter6hunter6
                CREATE USER a IDENTIFIED BY hunter7""")).doesNotContain("hunter").contains("appuser/", "localhost:1521", "bob:");
    }

    private Incident incident() {
        LogEntry error = LogEntry.parse(List.of("2026-01-01T10:00:01.000Z ERROR 1 --- [shop] [main] c.S : Cannot connect")).getFirst();
        return new Incident("1", "shop", Incident.Status.ANALYZING, 1, error.timestamp(), error.timestamp(), error, List.of(), null, null);
    }

    private void toolCalls(String... calls) {
        answers.add(response("completed", "{\"type\":\"reasoning\",\"id\":\"rs_1\",\"summary\":[],\"encrypted_content\":\"opaque-reasoning\"},"
                + String.join(",", calls)));
    }

    private String call(String name, String input) {
        return "{\"type\":\"function_call\",\"call_id\":\"call_%s\",\"name\":\"%s\",\"arguments\":%s}"
                .formatted(System.nanoTime(), name, JsonMapper.builder().build().writeValueAsString(input));
    }

    private static String response(String status, String output) {
        return """
                {"id":"resp_1","object":"response","model":"grok-4.7","status":"%s","incomplete_details":null,
                 "output":[%s],"usage":{"input_tokens":10,"output_tokens":5}}""".formatted(status, output);
    }

    private void write(String path, String text) throws IOException {
        Path file = root.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }
}
