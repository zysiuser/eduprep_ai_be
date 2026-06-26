package com.company.be;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("local")
class BeApplicationTests {

    @Test
    void contextLoads() {
        // Verifies the full Spring context boots (uses in-memory H2 via the 'local' profile).
    }
}
