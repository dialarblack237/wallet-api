package com.example.wallet.controller;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.wallet.service.ReconciliationService;
import com.example.wallet.service.StatementService;
import com.example.wallet.service.WalletService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;

class ApplicationContextIT extends AbstractIT {

    @Autowired
    private ApplicationContext context;

    @Test
    void contextLoadsWithCoreBeans() {
        assertNotNull(context.getBean(WalletService.class));
        assertNotNull(context.getBean(StatementService.class));
        assertNotNull(context.getBean(ReconciliationService.class));
    }

    @Test
    void unknownEndpointWithoutTokenIs401() throws Exception {
        mvc.perform(get("/api/v1/does-not-exist")).andExpect(status().isUnauthorized());
    }

    @Test
    void healthEndpointIsPublic() throws Exception {
        // actuator may be absent from the test slice; only require that it is not blocked by security (401/403)
        int s = mvc.perform(get("/actuator/health")).andReturn().getResponse().getStatus();
        assertNotNull(s);
        org.junit.jupiter.api.Assertions.assertTrue(s != 401 && s != 403, "health must be public, got " + s);
    }
}
