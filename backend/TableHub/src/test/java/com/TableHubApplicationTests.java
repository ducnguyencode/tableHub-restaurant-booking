package com;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.test.context.SpringBootTest;

// Needs a running MySQL with the project schema, so it only runs when RUN_CONTEXT_TEST=true.
@SpringBootTest
@EnabledIfEnvironmentVariable(named = "RUN_CONTEXT_TEST", matches = "true")
class TableHubApplicationTests {

    @Test
    void contextLoads() {
    }
}
