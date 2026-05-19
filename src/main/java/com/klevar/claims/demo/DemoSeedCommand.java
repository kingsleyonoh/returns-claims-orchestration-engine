package com.klevar.claims.demo;

import java.security.SecureRandom;
import java.sql.DriverManager;
import java.time.Clock;
import java.util.Base64;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;

public final class DemoSeedCommand {

    private static final SecureRandom RANDOM = new SecureRandom();

    private DemoSeedCommand() {
    }

    public static void main(String[] args) throws Exception {
        Map<String, String> env = System.getenv();
        Properties properties = System.getProperties();
        String generatedApiKey = read(properties, env, "DEMO_TENANT_API_KEY", null);
        boolean generated = generatedApiKey == null || generatedApiKey.isBlank();
        if (generated) {
            generatedApiKey = generateApiKey();
        }

        DemoSeedConfiguration configuration = new DemoSeedConfiguration(
                read(properties, env, "DEMO_TENANT_SLUG", "demo"),
                read(properties, env, "DEMO_TENANT_DISPLAY_NAME", "Demo Returns Co"),
                read(properties, env, "DEMO_TENANT_LEGAL_NAME", "Demo Returns Co Ltd"),
                read(properties, env, "ADMIN_BOOTSTRAP_EMAIL", "admin@demo.returns.example"),
                read(properties, env, "DEMO_ADMIN_DISPLAY_NAME", "Demo Admin"),
                read(properties, env, "DEFAULT_TENANT_TIMEZONE", "UTC"),
                read(properties, env, "DEFAULT_TENANT_CURRENCY", "USD"),
                generatedApiKey,
                required(properties, env, "API_KEY_PEPPER"));

        String url = read(properties, env, "DATABASE_URL", "jdbc:postgresql://localhost:15432/returns_claims");
        String user = read(properties, env, "POSTGRES_USER", "returns_claims");
        String password = read(properties, env, "POSTGRES_PASSWORD", "placeholder");

        try (var connection = DriverManager.getConnection(url, user, password)) {
            DemoSeedResult result = new DemoSeedService(Clock.systemUTC()).seed(connection, configuration);
            printResult(result, generated, generatedApiKey);
        }
    }

    private static void printResult(DemoSeedResult result, boolean generated, String apiKey) {
        System.out.printf(Locale.ROOT,
                "Seeded demo tenant %s: carriers=%d shipments=%d claimCases=%d futureTablesAvailable=%s%n",
                result.tenantId(), result.carrierAccountsSeeded(), result.shipmentsSeeded(),
                result.claimCasesSeeded(), result.futureTablesAvailable());
        if (generated) {
            System.out.println("Generated demo API key (save now; only the hash is stored): " + apiKey);
        } else {
            System.out.println("Demo API key supplied through environment; only the hash is stored.");
        }
    }

    private static String required(Properties properties, Map<String, String> env, String name) {
        String value = read(properties, env, name, null);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " is required for demo seeding");
        }
        return value;
    }

    private static String read(Properties properties, Map<String, String> env, String name, String defaultValue) {
        String propertyValue = properties.getProperty(toPropertyName(name));
        if (propertyValue != null && !propertyValue.isBlank()) {
            return propertyValue;
        }
        String envValue = env.get(name);
        return envValue == null || envValue.isBlank() ? defaultValue : envValue;
    }

    private static String toPropertyName(String envName) {
        return "demo.seed." + envName.toLowerCase(Locale.ROOT).replace('_', '-');
    }

    private static String generateApiKey() {
        byte[] keyBytes = new byte[32];
        RANDOM.nextBytes(keyBytes);
        return "rce_" + Base64.getUrlEncoder().withoutPadding().encodeToString(keyBytes);
    }
}
