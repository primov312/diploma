package com.rocketcredit.backend;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * Boots the full application against a throwaway PostgreSQL 16; Flyway runs the real schema.
 * One container serves every test class so the cached Spring context keeps a live database.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
public abstract class AbstractIntegrationTest {

    // One PostgreSQL container shared by every integration test.
    @ServiceConnection
    protected static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    static {
        POSTGRES.start(); // singleton for the whole test JVM; Testcontainers' reaper removes it afterwards
    }

    @Autowired protected MockMvc mvc;
    @Autowired protected com.rocketcredit.backend.consents.ConsentService consentService;
    @Autowired protected org.springframework.jdbc.core.JdbcTemplate testJdbc;

    /** The React client's CSRF material: XSRF-TOKEN cookie plus its value for the X-XSRF-TOKEN header. */
    protected record Csrf(Cookie cookie, String headerName, String token) {}

    /** Read the CSRF cookie and token from GET /api/csrf. */
    protected Csrf fetchCsrf() throws Exception {
        var result = mvc.perform(get("/api/csrf")).andExpect(status().isOk()).andReturn();
        Cookie cookie = result.getResponse().getCookie("XSRF-TOKEN");
        String body = result.getResponse().getContentAsString();
        return new Csrf(cookie, JsonPath.read(body, "$.headerName"), JsonPath.read(body, "$.token"));
    }

    /** Attach the CSRF cookie and header to a request. */
    protected MockHttpServletRequestBuilder withCsrf(MockHttpServletRequestBuilder builder, Csrf csrf) {
        return builder.cookie(csrf.cookie()).header(csrf.headerName(), csrf.token());
    }

    /** JSON POST with CSRF. */
    protected MockHttpServletRequestBuilder postJson(String path, String body, Csrf csrf) {
        return withCsrf(post(path).contentType(MediaType.APPLICATION_JSON).content(body), csrf);
    }

    /** A random e-mail address for a fresh account. */
    protected static String uniqueEmail() {
        return "user-" + UUID.randomUUID().toString().substring(0, 8) + "@example.test";
    }

    /** JSON bodies for register and login. */
    protected static String registerJson(String email, String password, String name) {
        return "{\"email\":\"%s\",\"password\":\"%s\",\"displayName\":\"%s\"}".formatted(email, password, name);
    }

    protected static String loginJson(String email, String password) {
        return "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password);
    }

    /**
     * Registers an account and records every consent, like a customer who accepted all three boxes on the consent
     * screen. Use {@link #registerWithoutConsent} to test what happens before consent is given.
     */
    protected void register(String email, String password) throws Exception {
        registerWithoutConsent(email, password);
        // stored e-mails are normalized (trim + lower case), so look the account up the same way
        consentService.grantAll(testJdbc.queryForObject("SELECT id FROM users WHERE email=?", Long.class,
                com.rocketcredit.backend.users.UserService.normalizeEmail(email)));
    }

    /** Register an account without recording any consent. */
    protected void registerWithoutConsent(String email, String password) throws Exception {
        mvc.perform(postJson("/api/auth/register", registerJson(email, password, "Test User"), fetchCsrf()))
                .andExpect(status().isCreated());
    }

    /** Sign in and return the session. */
    protected MockHttpSession login(String email, String password) throws Exception {
        var result = mvc.perform(postJson("/api/auth/login", loginJson(email, password), fetchCsrf()))
                .andExpect(status().isOk()).andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
    }

    /** Register, sign in and return the session. */
    protected MockHttpSession registerAndLogin(String email) throws Exception {
        register(email, "password-123");
        return login(email, "password-123");
    }

    // ---- roles (AI-assisted (Claude), 2026; reviewed by the author) ------------------------------

    protected static final String DEMO_PASSWORD = "rocket-demo-123";

    /** Signs in a seeded demo account by its local part, e.g. "admin", "netflix", "riley". */
    protected MockHttpSession loginDemo(String who) throws Exception {
        return login(who + "@demo.rocket.local", DEMO_PASSWORD);
    }

    /** A fresh partner for one test, so the three demo catalogues stay exactly as seeded. */
    protected long createPartner(String cap) {
        String slug = "t" + UUID.randomUUID().toString().substring(0, 8);
        return testJdbc.queryForObject("INSERT INTO partners(slug, display_name, amount_cap) VALUES (?, ?, ?::numeric) RETURNING id",
                Long.class, slug, "Test store " + slug, cap);
    }

    /** Creates a seller for the partner through the administrator API and signs it in. */
    protected MockHttpSession createSeller(MockHttpSession admin, long partnerId, String email) throws Exception {
        mvc.perform(postJson("/api/admin/users/sellers",
                        "{\"email\":\"%s\",\"displayName\":\"Test Seller\",\"partnerId\":%d,\"password\":\"seller-pass-1\"}"
                                .formatted(email, partnerId), fetchCsrf()).session(admin))
                .andExpect(status().isCreated());
        return login(email, "seller-pass-1");
    }
}
