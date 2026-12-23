package com.rebates;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

import java.net.CookieManager;
import java.net.HttpCookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.util.Base64;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Starts and stops the real app, because a login has to outlive a restart. */
class LoginTest {
    private static final String PASSWORD = "only-for-these-tests";

    private final CookieManager cookies = new CookieManager();
    private final HttpClient browser = HttpClient.newBuilder().cookieHandler(cookies).build();
    private ConfigurableApplicationContext app;

    private static ConfigurableApplicationContext start(String password, String address) {
        return new SpringApplicationBuilder(App.class).run("--server.port=0", "--server.address=" + address,
                "--rebates.user=tester", "--rebates.password=" + password, "--spring.datasource.url=" + AppTest.DATABASE);
    }

    @BeforeEach
    void start() { app = start(PASSWORD, "127.0.0.1"); }

    @AfterEach
    void stop() { app.close(); }

    private void restart(String password) {
        stop();
        app = start(password, "127.0.0.1");
    }

    private HttpRequest.Builder to(String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + app.getEnvironment().getProperty("local.server.port") + path));
    }

    private HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
        return browser.send(request.build(), BodyHandlers.ofString());
    }

    private HttpResponse<String> get(String path) throws Exception { return send(to(path)); }

    private static HttpRequest.Builder form(HttpRequest.Builder to, String body) {
        return to.header("Content-Type", "application/x-www-form-urlencoded").POST(BodyPublishers.ofString(body));
    }

    private HttpResponse<String> login(String password) throws Exception {
        return send(form(to("/login"), "user=tester&password=" + password));
    }

    private static String target(HttpResponse<?> response) {
        assertEquals(302, response.statusCode());
        return URI.create(response.headers().firstValue("Location").orElseThrow()).getPath();
    }

    @Test
    void nothingOpensWithoutALogin() throws Exception {
        for (String path : List.of("/", "/agreements", "/agreements/1", "/sales", "/report", "/no-such-page")) {
            assertEquals("/login", target(get(path)), path);
        }
        assertEquals("/login", target(send(form(to("/agreements/1/submit"), ""))));
        assertEquals(401, get("/api/report").statusCode());
        assertEquals(401, send(to("/api/sales").header("Content-Type", "text/csv").POST(BodyPublishers.ofString("x"))).statusCode());

        HttpResponse<String> page = get("/login");
        assertEquals(200, page.statusCode());
        assertFalse(page.body().contains("href=\"/report\""));
        assertTrue(page.headers().firstValue("Content-Security-Policy").orElse("").contains("frame-ancestors 'none'"));
        assertEquals(200, get("/style.css").statusCode());
    }

    @Test
    void onlyTheRightPasswordWorks() throws Exception {
        assertEquals("/login", target(login("wrong-password")));
        assertTrue(get("/login?error").body().contains("Wrong user name or password"));
        assertEquals("/login", target(get("/report")));

        // Back to the page that was asked for.
        assertEquals("/report", target(login(PASSWORD)));
        assertTrue(get("/report").body().contains("Log out"));
    }

    @Test
    void loggingOutNeedsTheButton() throws Exception {
        login(PASSWORD);
        assertEquals(404, get("/logout").statusCode());
        assertEquals(200, get("/report").statusCode());
        assertEquals("/login", target(send(form(to("/logout"), ""))));
        assertEquals("/login", target(get("/report")));
    }

    @Test
    void loginSurvivesARestartUntilThePasswordChanges() throws Exception {
        login(PASSWORD);
        restart(PASSWORD);
        assertEquals("/agreements/99", target(send(form(to("/agreements/99/submit"), ""))));
        assertEquals(200, get("/report").statusCode());
        restart("a-different-password");
        assertEquals("/login", target(get("/report")));
    }

    @Test
    void cookiesArePrivate() throws Exception {
        HttpResponse<String> response = send(form(to("/login").header("X-Forwarded-Proto", "https"), "user=tester&password=" + PASSWORD));
        List<String> sent = response.headers().allValues("Set-Cookie");
        assertEquals(2, sent.size(), sent.toString());
        for (String cookie : sent) {
            assertTrue(cookie.contains("Secure") && cookie.contains("HttpOnly") && cookie.contains("SameSite=Lax"), cookie);
            assertFalse(HttpCookie.parse(cookie).getFirst().getValue().contains(PASSWORD));
        }
    }

    @Test
    void otherSitesCannotSendForms() throws Exception {
        assertEquals(403, send(form(to("/login").header("Sec-Fetch-Site", "cross-site"), "user=tester&password=" + PASSWORD)).statusCode());
        login(PASSWORD);
        assertEquals(403, send(form(to("/agreements/1/submit").header("Sec-Fetch-Site", "cross-site"), "")).statusCode());
        assertEquals(403, send(form(to("/logout").header("Sec-Fetch-Site", "same-site"), "")).statusCode());
        assertEquals(200, get("/report").statusCode());
    }

    @Test
    void theApiTakesThePasswordWithEachRequest() throws Exception {
        for (String[] attempt : new String[][] {{"tester:" + PASSWORD, "200"}, {"tester:wrong-password", "401"}, {"other:" + PASSWORD, "401"}}) {
            HttpResponse<String> response = send(to("/api/report").header("Authorization",
                    "Basic " + Base64.getEncoder().encodeToString(attempt[0].getBytes())));
            assertEquals(attempt[1], String.valueOf(response.statusCode()), attempt[0]);
        }
        assertTrue(cookies.getCookieStore().getCookies().isEmpty());
    }

    @Test
    void refusesToStartUnprotected() {
        for (String[] unsafe : new String[][] {{"", "0.0.0.0", "Set APP_PASSWORD"}, {"too-short", "127.0.0.1", "at least 12"}}) {
            Throwable problem = assertThrows(Exception.class, () -> start(unsafe[0], unsafe[1]).close());
            while (problem.getCause() != null) problem = problem.getCause();
            assertTrue(problem.getMessage().contains(unsafe[2]), problem.getMessage());
        }
    }
}
