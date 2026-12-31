package com.bot.notificationservice;

import com.bot.notificationservice.controller.HealthController;
import com.bot.notificationservice.filter.RequestFilter;
import com.fierhub.configures.ValidateRoute;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class HealthControllerTest {

    @Test
    void healthEndpointIsAccessibleWithoutTokenOrPermissions() throws Exception {
        RequestFilter filter = new RequestFilter();
        ReflectionTestUtils.setField(filter, "validateRoute", new ValidateRoute());

        MockMvc mockMvc = MockMvcBuilders
                .standaloneSetup(new HealthController())
                .addFilters(filter)
                .build();

        mockMvc.perform(get("/api/public/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.service").value("bts-notification-service"))
                .andExpect(jsonPath("$.timestamp").exists());
    }
}
