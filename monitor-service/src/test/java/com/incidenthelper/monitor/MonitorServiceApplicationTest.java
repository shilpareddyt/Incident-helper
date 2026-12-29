package com.incidenthelper.monitor;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/** Starts the application with the real application.yml. */
@SpringBootTest(properties = {"monitor.scan-existing=false", "monitor.poll-interval=1h"})
class MonitorServiceApplicationTest {

    @Autowired
    MonitorProperties properties;

    @Test
    void configuredServicesExist() {
        assertThat(properties.services()).isNotEmpty()
                .allSatisfy(s -> assertThat(Files.isDirectory(properties.rootPath().resolve(s.code()))).isTrue());
    }
}
