package org.postfly.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.postfly.IntegrationTest;
import org.postfly.PostflyApplication;
import org.postfly.SecondPostfly;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.jdbc.autoconfigure.JdbcConnectionDetails;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * A key that Postfly made before keys had scopes, once the database is migrated: it may read and
 * write, as it could before. The test sets a database up as the release before did, with a key in
 * it, and starts a Postfly of this version on it.
 */
@IntegrationTest
class ApiKeyScopeMigrationTests {

    /** The last migration of the release before keys had scopes. */
    private static final String BEFORE_THE_SCOPES = "2";

    private static final String ENCRYPTION_KEY = "AQIDBAUGBwgJCgsMDQ4PEBESExQVFhcYGRobHB0eHyA=";

    @Autowired private JdbcConnectionDetails database;

    @Autowired private JdbcClient jdbc;

    @TempDir private Path temp;

    private String name;
    private String url;
    private ConfigurableApplicationContext postfly;

    @BeforeEach
    void createADatabase() {
        name = "scopes_" + UUID.randomUUID().toString().replace("-", "");
        jdbc.sql("CREATE DATABASE " + name).update();
        url = database.getJdbcUrl().replaceFirst("(jdbc:postgresql://[^/]+/)[^?]*", "$1" + name);
    }

    @AfterEach
    void dropTheDatabase() {
        if (postfly != null) {
            postfly.close();
        }
        jdbc.sql("DROP DATABASE " + name + " WITH (FORCE)").update();
    }

    @Test
    void keyFromBeforeTheScopesMayStillReadAndWrite() throws Exception {
        Flyway.configure()
                .dataSource(url, database.getUsername(), database.getPassword())
                .target(BEFORE_THE_SCOPES)
                .load()
                .migrate();
        JdbcClient before =
                JdbcClient.create(
                        new DriverManagerDataSource(
                                url, database.getUsername(), database.getPassword()));
        String key = ApiKeySecret.create();
        before.sql("INSERT INTO api_keys (name, prefix, key_hash) VALUES ('deploys', ?, ?)")
                .params(ApiKeySecret.prefixOf(key), ApiKeySecret.hash(key))
                .update();

        postfly = start();

        assertThat(before.sql("SELECT unnest(scopes) FROM api_keys").query(String.class).list())
                .containsExactly("read", "write");
        assertThat(send("GET", "/api/sources", key)).as("it reads").isEqualTo(200);
        // A key that may not change anything is answered 403. This one gets in and learns that
        // there is no such source.
        assertThat(send("PATCH", "/api/sources/" + UUID.randomUUID(), key))
                .as("it writes")
                .isEqualTo(404);
    }

    private ConfigurableApplicationContext start() {
        Map<String, Object> settings = SecondPostfly.settings(database);
        settings.put("POSTFLY_DATABASE_URL", url);
        settings.put("POSTFLY_DATA_DIR", temp.toString());
        return new SpringApplicationBuilder(PostflyApplication.class)
                .properties(settings)
                // As an argument, because the key that the tests run with is set in a file, and a
                // file wins over the settings above.
                .run("--postfly.encryption-key=" + ENCRYPTION_KEY);
    }

    /** Sends a request with the key to the Postfly of this test, and returns its status. */
    private int send(String method, String path, String key) throws Exception {
        String port = postfly.getEnvironment().getProperty("local.server.port");
        HttpRequest request =
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                        .header("Authorization", "Bearer " + key)
                        .header("Content-Type", "application/json")
                        .method(method, HttpRequest.BodyPublishers.ofString("{}"))
                        .build();
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
        }
    }
}
