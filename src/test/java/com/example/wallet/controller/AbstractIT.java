package com.example.wallet.controller;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.jayway.jsonpath.JsonPath;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * Shared setup for the HTTP integration tests. All subclasses use the same Spring context (and the
 * same in-memory H2 database), so every test creates its own users with unique e-mail addresses.
 */
@SpringBootTest(properties = {
        "app.bootstrap.admin-email=admin@it.test",
        "app.bootstrap.admin-password=admin-password-1",
        "app.dev-data.enabled=false"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
abstract class AbstractIT {

    static final String ADMIN_EMAIL = "admin@it.test";
    static final String ADMIN_PASSWORD = "admin-password-1";
    static final String PASSWORD = "password-123";

    @Autowired
    protected MockMvc mvc;

    /** A registered user: id, e-mail and bearer token. */
    record Session(long id, String email, String token) {
        String bearer() {
            return "Bearer " + token;
        }
    }

    protected static String uniqueEmail(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8) + "@it.test";
    }

    protected static String key() {
        return "key-" + UUID.randomUUID();
    }

    protected Session register(String prefix) throws Exception {
        String email = uniqueEmail(prefix);
        MvcResult r = mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD
                                + "\",\"displayName\":\"" + prefix + "\"}"))
                .andReturn();
        String body = r.getResponse().getContentAsString();
        if (r.getResponse().getStatus() != 201) {
            throw new IllegalStateException("register failed: " + r.getResponse().getStatus() + " " + body);
        }
        Number id = JsonPath.read(body, "$.user.id");
        return new Session(id.longValue(), email, JsonPath.read(body, "$.accessToken"));
    }

    protected Session admin() throws Exception {
        MvcResult r = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + ADMIN_EMAIL + "\",\"password\":\"" + ADMIN_PASSWORD + "\"}"))
                .andReturn();
        String body = r.getResponse().getContentAsString();
        if (r.getResponse().getStatus() != 200) {
            throw new IllegalStateException("admin login failed: " + r.getResponse().getStatus() + " " + body);
        }
        Number id = JsonPath.read(body, "$.user.id");
        return new Session(id.longValue(), ADMIN_EMAIL, JsonPath.read(body, "$.accessToken"));
    }

    protected long openAccount(Session s) throws Exception {
        return openAccount(s, "XAF");
    }

    protected long openAccount(Session s, String currency) throws Exception {
        MvcResult r = mvc.perform(post("/api/v1/accounts").header("Authorization", s.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"currency\":\"" + currency + "\"}"))
                .andReturn();
        if (r.getResponse().getStatus() != 201) {
            throw new IllegalStateException("open account failed: " + r.getResponse().getContentAsString());
        }
        Number id = JsonPath.read(r.getResponse().getContentAsString(), "$.id");
        return id.longValue();
    }

    protected void fund(Session admin, long accountId, long amount) throws Exception {
        MvcResult r = mvc.perform(post("/api/v1/transactions/deposit").header("Authorization", admin.bearer())
                        .header("Idempotency-Key", key()).contentType(MediaType.APPLICATION_JSON)
                        .content(depositJson(accountId, amount)))
                .andReturn();
        if (r.getResponse().getStatus() != 201) {
            throw new IllegalStateException("fund failed: " + r.getResponse().getContentAsString());
        }
    }

    protected long balance(Session s, long accountId) throws Exception {
        MvcResult r = mvc.perform(get("/api/v1/accounts/" + accountId).header("Authorization", s.bearer())).andReturn();
        Number b = JsonPath.read(r.getResponse().getContentAsString(), "$.balance");
        return b.longValue();
    }

    protected static String depositJson(long accountId, long amount) {
        return "{\"accountId\":" + accountId + ",\"amount\":" + amount + ",\"currency\":\"XAF\"}";
    }

    protected static String withdrawJson(long accountId, long amount) {
        return depositJson(accountId, amount);
    }

    protected static String transferJson(long from, long to, long amount) {
        return "{\"sourceAccountId\":" + from + ",\"destinationAccountId\":" + to + ",\"amount\":" + amount
                + ",\"currency\":\"XAF\",\"description\":\"it\"}";
    }

    /** Performs a transfer and returns the raw result. */
    protected MvcResult transfer(Session s, String idemKey, long from, long to, long amount) throws Exception {
        return mvc.perform(post("/api/v1/transactions/transfer").header("Authorization", s.bearer())
                        .header("Idempotency-Key", idemKey).contentType(MediaType.APPLICATION_JSON)
                        .content(transferJson(from, to, amount)))
                .andReturn();
    }

    protected static long idOf(MvcResult r) throws Exception {
        Number n = JsonPath.read(r.getResponse().getContentAsString(), "$.id");
        return n.longValue();
    }
}
