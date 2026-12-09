package com.example.wallet.controller;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

class AuthFlowIT extends AbstractIT {

    private String registerJson(String email, String password) {
        return "{\"email\":\"" + email + "\",\"password\":\"" + password + "\",\"displayName\":\"Test\"}";
    }

    @Test
    void registerReturnsTokenAndUserWithRoleUser() throws Exception {
        String email = uniqueEmail("reg");
        mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(registerJson(email, PASSWORD)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.tokenType", is("Bearer")))
                .andExpect(jsonPath("$.expiresIn", is(3600)))
                .andExpect(jsonPath("$.user.email", is(email)))
                .andExpect(jsonPath("$.user.role", is("USER")))
                .andExpect(jsonPath("$.user.password").doesNotExist());
    }

    @Test
    void registerCannotSelfAssignAdminRole() throws Exception {
        mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + uniqueEmail("sneaky") + "\",\"password\":\"" + PASSWORD
                                + "\",\"displayName\":\"x\",\"role\":\"ADMIN\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.user.role", is("USER")));
    }

    @Test
    void registerDuplicateEmailIsConflictEvenWithDifferentCase() throws Exception {
        String email = uniqueEmail("dup");
        mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content(registerJson(email, PASSWORD))).andExpect(status().isCreated());
        mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(registerJson(email.toUpperCase(), PASSWORD)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status", is(409)));
    }

    @Test
    void registerValidationReportsFields() throws Exception {
        mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"not-an-email\",\"password\":\"short\",\"displayName\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", is("validation failed")))
                .andExpect(jsonPath("$.details", not(hasSize(0))));
    }

    @Test
    void malformedJsonIsBadRequest() throws Exception {
        mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON).content("{nope"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void loginWithCorrectCredentials() throws Exception {
        Session s = register("login");
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + s.email() + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.user.id", is((int) s.id())));
    }

    @Test
    void loginIsCaseInsensitiveOnEmail() throws Exception {
        Session s = register("case");
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + s.email().toUpperCase() + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk());
    }

    @Test
    void loginWithWrongPasswordIs401() throws Exception {
        Session s = register("wrongpw");
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + s.email() + "\",\"password\":\"wrong-password\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message", is("invalid email or password")));
    }

    @Test
    void loginWithUnknownEmailGivesTheSame401() throws Exception {
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + uniqueEmail("ghost") + "\",\"password\":\"whatever-123\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message", is("invalid email or password")));
    }

    @Test
    void bootstrapAdminCanLoginWithAdminRole() throws Exception {
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + ADMIN_EMAIL + "\",\"password\":\"" + ADMIN_PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.role", is("ADMIN")));
    }

    @Test
    void meReturnsTheCallerProfile() throws Exception {
        Session s = register("me");
        mvc.perform(get("/api/v1/users/me").header("Authorization", s.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email", is(s.email())))
                .andExpect(jsonPath("$.role", is("USER")));
    }

    @Test
    void protectedEndpointWithoutTokenIs401() throws Exception {
        mvc.perform(get("/api/v1/users/me")).andExpect(status().isUnauthorized());
    }

    @Test
    void garbageTokenIs401() throws Exception {
        mvc.perform(get("/api/v1/users/me").header("Authorization", "Bearer not.a.jwt"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void nonBearerSchemeIs401() throws Exception {
        Session s = register("basic");
        mvc.perform(get("/api/v1/users/me").header("Authorization", "Token " + s.token()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void adminPromotesUserAndRoleTakesEffectImmediately() throws Exception {
        Session admin = admin();
        Session u = register("promote");
        mvc.perform(get("/api/v1/admin/reconciliation").header("Authorization", u.bearer()))
                .andExpect(status().isForbidden());

        mvc.perform(patch("/api/v1/users/" + u.id() + "/role").header("Authorization", admin.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"ADMIN\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role", is("ADMIN")));

        // same token, new role: the filter reads the role from the database on every request
        mvc.perform(get("/api/v1/admin/reconciliation").header("Authorization", u.bearer()))
                .andExpect(status().isOk());
    }

    @Test
    void userCannotChangeRoles() throws Exception {
        Session u = register("norole");
        mvc.perform(patch("/api/v1/users/" + u.id() + "/role").header("Authorization", u.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"ADMIN\"}"))
                .andExpect(status().isForbidden());
    }
}
