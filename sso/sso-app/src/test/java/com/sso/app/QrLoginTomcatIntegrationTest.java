package com.sso.app;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class QrLoginTomcatIntegrationTest {

    @TempDir
    static Path tempDir;

    @DynamicPropertySource
    static void registerSqliteProperties(DynamicPropertyRegistry registry) {
        registry.add("sso.storage.sqlite.path", () -> tempDir.resolve("test-tomcat-sso.db").toString());
    }

    @LocalServerPort
    private int port;

    @Test
    void authenticatedMobileBrowserKeepsSessionWhenOpeningQrLoginLink() throws Exception {
        String baseUrl = "http://localhost:" + port;

        CookieManager mobileCookies = new CookieManager();
        mobileCookies.setCookiePolicy(CookiePolicy.ACCEPT_ALL);
        HttpClient mobileClient = HttpClient.newBuilder()
                .cookieHandler(mobileCookies)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();

        // 1. Mobile opens /login and extracts CSRF token
        HttpResponse<String> loginPage = mobileClient.send(
                HttpRequest.newBuilder(URI.create(baseUrl + "/login")).GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertThat(loginPage.statusCode()).isEqualTo(200);
        String csrf = extractCsrf(loginPage.body());

        // 2. Mobile logs in with password
        String formBody = "factorType=PASSWORD&identifier=admin&password=password123&_csrf="
                + URLEncoder.encode(csrf, StandardCharsets.UTF_8);
        HttpResponse<String> loginSubmit = mobileClient.send(
                HttpRequest.newBuilder(URI.create(baseUrl + "/login"))
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(HttpRequest.BodyPublishers.ofString(formBody))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertThat(loginSubmit.statusCode()).isEqualTo(302);
        assertThat(loginSubmit.headers().firstValue("Location")).hasValueSatisfying(loc -> assertThat(loc).endsWith("/"));

        // Confirm mobile is authenticated on /
        HttpResponse<String> welcome = mobileClient.send(
                HttpRequest.newBuilder(URI.create(baseUrl + "/")).GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertThat(welcome.statusCode()).isEqualTo(200);
        assertThat(welcome.body()).contains("Welcome,");

        // 3. PC creates a QR session
        CookieManager pcCookies = new CookieManager();
        pcCookies.setCookiePolicy(CookiePolicy.ACCEPT_ALL);
        HttpClient pcClient = HttpClient.newBuilder()
                .cookieHandler(pcCookies)
                .build();
        pcClient.send(HttpRequest.newBuilder(URI.create(baseUrl + "/login?factor=QR")).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        HttpResponse<String> qrResp = pcClient.send(
                HttpRequest.newBuilder(URI.create(baseUrl + "/login/qr")).GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertThat(qrResp.statusCode()).isEqualTo(200);
        String qrId = new ObjectMapper().readTree(qrResp.body()).get("qrId").asText();

        // 4. Mobile clicks the scanned QR link /qr-login?qrId=...
        HttpResponse<String> qrLoginPage = mobileClient.send(
                HttpRequest.newBuilder(URI.create(baseUrl + "/qr-login?qrId=" + qrId)).GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertThat(qrLoginPage.statusCode()).isEqualTo(200);
        assertThat(qrLoginPage.body()).contains("Xác nhận đăng nhập QR");

        // 5. Mobile still has session on /
        HttpResponse<String> welcomeAfter = mobileClient.send(
                HttpRequest.newBuilder(URI.create(baseUrl + "/")).GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertThat(welcomeAfter.statusCode()).isEqualTo(200);
        assertThat(welcomeAfter.body()).contains("Welcome,");
    }

    private static String extractCsrf(String html) {
        Matcher m = Pattern.compile("name=\"_csrf\"\\s+value=\"([^\"]+)\"").matcher(html);
        assertThat(m.find()).isTrue();
        return m.group(1);
    }
}
