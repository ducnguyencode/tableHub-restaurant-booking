package com;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.entities.Restaurant;
import com.entities.User;
import jakarta.persistence.EntityManager;
import jakarta.servlet.Filter;
import jakarta.servlet.http.Cookie;
import java.math.BigDecimal;
import java.util.Date;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@Transactional
class AdminSignInIntegrationTest {
    private static final String PASSWORD = "test-only-password";
    private static final String REFRESH_COOKIE = "tablehub_refresh";
    private static final String AUTH = "/api/v1/auth";

    @Autowired WebApplicationContext web;
    @Autowired @Qualifier("springSecurityFilterChain") Filter security;
    @Autowired EntityManager database;
    @Autowired PasswordEncoder passwords;
    @Autowired ObjectMapper json;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(web).addFilters(security).build();
    }

    @Test
    void checksAdminRoleAndRevokesTheSessionOnSignOut() throws Exception {
        User admin = account("ADMIN", "ACTIVE");
        User customer = account("USER", "ACTIVE");
        var restaurant = new Restaurant();
        restaurant.setName("Admin sign-in fixture");
        restaurant.setSlug("auth-" + UUID.randomUUID());
        restaurant.setAddress("Test address");
        restaurant.setStatus("PENDING_APPROVAL");
        restaurant.setSlotStepMinutes(30);
        restaurant.setEstimatedTurnMinutes(90);
        restaurant.setMaxAdvanceDays(30);
        restaurant.setAvgRating(BigDecimal.ZERO);
        restaurant.setConfirmationMode("AUTO");
        restaurant.setDepositPolicy("NONE");
        restaurant.setCreatedAt(new Date());
        restaurant.setUpdatedAt(new Date());
        database.persist(restaurant);
        String approval = "/api/v1/admin/restaurants/" + restaurant.getId() + "/approval";
        String request = "{\"action\":\"APPROVE\"}";

        mvc.perform(post(approval).contentType(MediaType.APPLICATION_JSON).content(request))
            .andExpect(status().isUnauthorized());

        String customerAccess = access(login(customer, PASSWORD).andExpect(status().isOk()).andReturn());
        mvc.perform(post(approval).header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAccess)
            .contentType(MediaType.APPLICATION_JSON).content(request)).andExpect(status().isForbidden());

        MvcResult initial = login(admin, PASSWORD).andExpect(status().isOk())
            .andExpect(jsonPath("$.platformRole").value("ADMIN"))
            .andExpect(cookie().httpOnly(REFRESH_COOKIE, true))
            .andExpect(cookie().path(REFRESH_COOKIE, AUTH)).andReturn();
        Cookie oldCookie = initial.getResponse().getCookie(REFRESH_COOKIE);
        String access = access(initial);
        mvc.perform(post(approval).header(HttpHeaders.AUTHORIZATION, "Bearer " + access)
            .contentType(MediaType.APPLICATION_JSON).content(request)).andExpect(status().isOk());

        var refreshed = sessionAction("/refresh", oldCookie).andExpect(status().isOk()).andReturn();
        Cookie newCookie = refreshed.getResponse().getCookie(REFRESH_COOKIE);
        assertNotEquals(oldCookie.getValue(), newCookie.getValue());
        sessionAction("/logout", newCookie).andExpect(status().isNoContent());

        mvc.perform(post(approval).header(HttpHeaders.AUTHORIZATION, "Bearer " + access)
            .contentType(MediaType.APPLICATION_JSON).content(request)).andExpect(status().isUnauthorized());
        sessionAction("/refresh", oldCookie).andExpect(status().isUnauthorized());
        sessionAction("/refresh", newCookie).andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsAnIncorrectPasswordAndALockedAdmin() throws Exception {
        login(account("ADMIN", "ACTIVE"), "wrong-password").andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.detail").value("Invalid email or password."));
        login(account("ADMIN", "LOCKED"), PASSWORD).andExpect(status().isUnauthorized());
    }

    private ResultActions sessionAction(String action, Cookie cookie) throws Exception {
        return mvc.perform(post(AUTH + action).cookie(cookie).contentType(MediaType.APPLICATION_JSON).content("{}"));
    }

    private ResultActions login(User user, String password) throws Exception {
        return mvc.perform(post(AUTH + "/login").contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(new Credentials(user.getEmail(), password))));
    }

    private String access(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString()).get("accessToken").asString();
    }

    private User account(String role, String status) {
        Date now = new Date();
        var user = new User("Test account", UUID.randomUUID() + "@example.test", passwords.encode(PASSWORD),
            role, status, 0, false, now, now);
        database.persist(user);
        return user;
    }

    private record Credentials(String email, String password) {}
}
