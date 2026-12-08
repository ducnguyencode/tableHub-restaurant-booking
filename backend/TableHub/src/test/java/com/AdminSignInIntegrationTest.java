package com;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.entities.DiningTable;
import com.entities.OpeningHour;
import com.entities.Restaurant;
import com.entities.RestaurantMember;
import com.entities.User;
import com.repositories.UserRepository;
import com.services.booking.BookingTime;
import jakarta.persistence.EntityManager;
import jakarta.servlet.Filter;
import jakarta.servlet.http.Cookie;
import java.math.BigDecimal;
import java.sql.Time;
import java.time.LocalDate;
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
    @Autowired UserRepository users;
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
        Restaurant restaurant = restaurant("PENDING_APPROVAL");
        database.persist(new RestaurantMember(restaurant, customer, "OWNER", "ACTIVE", new Date()));
        database.persist(new OpeningHour(restaurant, 1, Time.valueOf("17:00:00"), Time.valueOf("22:00:00")));
        database.persist(new DiningTable(restaurant, "T01", 1, 4, false, 0, 0, true));
        String approval = "/api/v1/admin/restaurants/" + restaurant.getId() + "/approval";
        String request = "{\"action\":\"APPROVE\"}";

        mvc.perform(post(approval).contentType(MediaType.APPLICATION_JSON).content(request))
            .andExpect(status().isUnauthorized());

        String customerAccess = access(login(customer, PASSWORD).andExpect(status().isOk()).andReturn());
        mvc.perform(post(approval).header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAccess)
            .contentType(MediaType.APPLICATION_JSON).content(request)).andExpect(status().isForbidden());

        MvcResult initial = login(admin, PASSWORD).andExpect(status().isOk())
            .andExpect(jsonPath("$.platformRole").value("ADMIN"))
            .andExpect(jsonPath("$.fullName").value(admin.getFullName()))
            .andExpect(jsonPath("$.email").value(admin.getEmail()))
            .andExpect(cookie().httpOnly(REFRESH_COOKIE, true))
            .andExpect(cookie().path(REFRESH_COOKIE, AUTH)).andReturn();
        Cookie oldCookie = initial.getResponse().getCookie(REFRESH_COOKIE);
        String access = access(initial);
        mvc.perform(post(approval).header(HttpHeaders.AUTHORIZATION, "Bearer " + access)
            .contentType(MediaType.APPLICATION_JSON).content(request)).andExpect(status().isOk());

        var refreshed = sessionAction("/refresh", oldCookie).andExpect(status().isOk())
            .andExpect(jsonPath("$.fullName").value(admin.getFullName()))
            .andExpect(jsonPath("$.email").value(admin.getEmail())).andReturn();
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

    @Test
    void signedInUserCanEditTheirNameAndPhoneButCannotChangeEmail() throws Exception {
        User user = account("USER", "ACTIVE");
        MvcResult signedIn = login(user, PASSWORD).andExpect(status().isOk()).andReturn();
        String bearer = "Bearer " + access(signedIn);
        String update = "{\"fullName\":\"Updated customer\",\"phone\":\"+84 123 456 789\"}";

        mvc.perform(get("/api/v1/me")).andExpect(status().isUnauthorized());
        mvc.perform(patch("/api/v1/me").contentType(MediaType.APPLICATION_JSON).content(update))
            .andExpect(status().isUnauthorized());
        mvc.perform(patch("/api/v1/me").header(HttpHeaders.AUTHORIZATION, bearer)
            .contentType(MediaType.APPLICATION_JSON).content(update))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.fullName").value("Updated customer"))
            .andExpect(jsonPath("$.phone").value("+84 123 456 789"))
            .andExpect(jsonPath("$.email").value(user.getEmail()));
        database.flush();
        database.clear();
        mvc.perform(get("/api/v1/me").header(HttpHeaders.AUTHORIZATION, bearer))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.fullName").value("Updated customer"))
            .andExpect(jsonPath("$.phone").value("+84 123 456 789"));
        sessionAction("/refresh", signedIn.getResponse().getCookie(REFRESH_COOKIE)).andExpect(status().isOk())
            .andExpect(jsonPath("$.fullName").value("Updated customer"));

        mvc.perform(patch("/api/v1/me").header(HttpHeaders.AUTHORIZATION, bearer)
            .contentType(MediaType.APPLICATION_JSON).content("{\"phone\":null}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.fullName").value("Updated customer"));
        assertNull(users.findById(user.getId()).orElseThrow().getPhone());
        mvc.perform(patch("/api/v1/me").header(HttpHeaders.AUTHORIZATION, bearer)
            .contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"another@example.test\"}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.detail").value("The sign-in email cannot be changed."));
        assertEquals(user.getEmail(), users.findById(user.getId()).orElseThrow().getEmail());
    }

    @Test
    void registrationIssuesACustomerSessionAndBookingsUseThatCustomerId() throws Exception {
        String email = UUID.randomUUID() + "@example.test";
        String request = json.writeValueAsString(new Registration("New customer", email, PASSWORD));
        MvcResult registered = mvc.perform(post(AUTH + "/register").contentType(MediaType.APPLICATION_JSON).content(request))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.platformRole").value("USER"))
            .andExpect(jsonPath("$.fullName").value("New customer"))
            .andExpect(jsonPath("$.email").value(email))
            .andExpect(cookie().httpOnly(REFRESH_COOKIE, true)).andReturn();
        User customer = users.findByEmail(email).orElseThrow();
        assertEquals("ACTIVE", customer.getStatus());
        assertNotEquals(PASSWORD, customer.getPasswordHash());
        assertTrue(passwords.matches(PASSWORD, customer.getPasswordHash()));

        Restaurant r = restaurant("ACTIVE");
        LocalDate date = LocalDate.now(BookingTime.VN_ZONE).plusDays(2);
        database.persist(new OpeningHour(r, date.getDayOfWeek().getValue(), Time.valueOf("17:00:00"), Time.valueOf("22:00:00")));
        database.persist(new DiningTable(r, "T01", 1, 4, false, 0, 0, true));
        String time = date.atTime(18, 0).atZone(BookingTime.VN_ZONE).toOffsetDateTime().toString();
        String booking = json.writeValueAsString(new Booking(r.getId(), time, 2, "New customer", "0123456789"));

        mvc.perform(post("/api/v1/reservations").contentType(MediaType.APPLICATION_JSON).content(booking))
            .andExpect(status().isUnauthorized());
        String adminAccess = access(login(account("ADMIN", "ACTIVE"), PASSWORD).andExpect(status().isOk()).andReturn());
        mvc.perform(post("/api/v1/reservations").header(HttpHeaders.AUTHORIZATION, "Bearer " + adminAccess)
            .contentType(MediaType.APPLICATION_JSON).content(booking)).andExpect(status().isForbidden());

        String customerAccess = access(registered);
        mvc.perform(post("/api/v1/reservations").header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAccess)
            .contentType(MediaType.APPLICATION_JSON).content(booking)).andExpect(status().isCreated())
            .andExpect(jsonPath("$.customerId").value(customer.getId().intValue()));
        mvc.perform(get("/api/v1/me/reservations").header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAccess))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));

        mvc.perform(post(AUTH + "/register").contentType(MediaType.APPLICATION_JSON).content(request))
            .andExpect(status().isConflict());
    }

    @Test
    void registeredOwnerSetsUpARestaurantForAdminReview() throws Exception {
        String slug = "new-restaurant-" + UUID.randomUUID();
        String application = """
            {"name":"New test restaurant","slug":"%s","address":"Test address"}
            """.formatted(slug);
        mvc.perform(post("/api/v1/restaurants").contentType(MediaType.APPLICATION_JSON).content(application))
            .andExpect(status().isUnauthorized());

        String admin = access(login(account("ADMIN", "ACTIVE"), PASSWORD).andExpect(status().isOk()).andReturn());
        mvc.perform(post("/api/v1/restaurants").contentType(MediaType.APPLICATION_JSON).content(application)
            .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)).andExpect(status().isForbidden());

        String registration = json.writeValueAsString(new Registration(
            "New owner", UUID.randomUUID() + "@example.test", PASSWORD));
        String owner = access(mvc.perform(post(AUTH + "/register").contentType(MediaType.APPLICATION_JSON).content(registration))
            .andExpect(status().isCreated()).andReturn());
        MvcResult submitted = mvc.perform(post("/api/v1/restaurants").contentType(MediaType.APPLICATION_JSON).content(application)
            .header(HttpHeaders.AUTHORIZATION, "Bearer " + owner))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.status").value("PENDING_APPROVAL"))
            .andExpect(jsonPath("$.memberRole").value("OWNER")).andReturn();
        long restaurantId = json.readTree(submitted.getResponse().getContentAsString()).get("id").asLong();
        database.flush();
        database.clear();
        String menuCategories = "/api/v1/management/restaurants/" + restaurantId + "/menu-categories";
        mvc.perform(post(menuCategories).header(HttpHeaders.AUTHORIZATION, "Bearer " + owner)
            .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"New category\",\"sortOrder\":0,\"active\":true}"))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.name").value("New category"));
        mvc.perform(get(menuCategories).header(HttpHeaders.AUTHORIZATION, "Bearer " + owner))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].name").value("New category"));
        mvc.perform(get("/api/v1/management/restaurants").header(HttpHeaders.AUTHORIZATION, "Bearer " + owner))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].profile.slug").value(slug))
            .andExpect(jsonPath("$[0].status").value("PENDING_APPROVAL"));
        mvc.perform(get("/api/v1/restaurants/{slug}", slug)).andExpect(status().isNotFound());

        String approval = "/api/v1/admin/restaurants/" + restaurantId + "/approval";
        String approve = "{\"action\":\"APPROVE\"}";
        mvc.perform(get("/api/v1/admin/restaurants").header(HttpHeaders.AUTHORIZATION, "Bearer " + owner))
            .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/restaurants").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content[?(@.id == " + restaurantId
                + " && @.requirements.activeOwner == true && @.requirements.openingHours == false)]").isNotEmpty());
        mvc.perform(post(approval).header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
            .contentType(MediaType.APPLICATION_JSON).content(approve)).andExpect(status().isConflict());
        mvc.perform(post(approval).header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
            .contentType(MediaType.APPLICATION_JSON).content("{\"action\":\"REJECT\",\"reason\":\" \"}"))
            .andExpect(status().isBadRequest());
        mvc.perform(post(approval).header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
            .contentType(MediaType.APPLICATION_JSON).content("{\"action\":\"REJECT\",\"reason\":\"Add opening hours\"}"))
            .andExpect(status().isOk());
        mvc.perform(get("/api/v1/management/restaurants").header(HttpHeaders.AUTHORIZATION, "Bearer " + owner))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].status").value("REJECTED"))
            .andExpect(jsonPath("$[0].statusReason").value("Add opening hours"));

        String management = "/api/v1/management/restaurants/" + restaurantId;
        mvc.perform(post(management + "/resubmit").header(HttpHeaders.AUTHORIZATION, "Bearer " + owner))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PENDING_APPROVAL"));
        String shift = "{\"dayOfWeek\":1,\"shiftName\":\"Dinner\",\"opensAt\":\"17:00\",\"closesAt\":\"22:00\"}";
        mvc.perform(post(management + "/opening-hours").contentType(MediaType.APPLICATION_JSON).content(shift))
            .andExpect(status().isUnauthorized());
        String outsider = access(login(account("USER", "ACTIVE"), PASSWORD).andExpect(status().isOk()).andReturn());
        mvc.perform(post(management + "/opening-hours").header(HttpHeaders.AUTHORIZATION, "Bearer " + outsider)
            .contentType(MediaType.APPLICATION_JSON).content(shift)).andExpect(status().isForbidden());
        var openingHour = mvc.perform(post(management + "/opening-hours").header(HttpHeaders.AUTHORIZATION, "Bearer " + owner)
                .contentType(MediaType.APPLICATION_JSON).content(shift)).andExpect(status().isCreated()).andReturn();
        long shiftId = json.readTree(openingHour.getResponse().getContentAsString()).get("id").asLong();
        String table = "{\"areaName\":\"Main room\",\"tableCode\":\"T01\",\"capacity\":4}";
        var diningTable = mvc.perform(post(management + "/tables").header(HttpHeaders.AUTHORIZATION, "Bearer " + owner)
                .contentType(MediaType.APPLICATION_JSON).content(table)).andExpect(status().isCreated()).andReturn();
        long tableId = json.readTree(diningTable.getResponse().getContentAsString()).get("id").asLong();
        mvc.perform(get(management + "/tables").header(HttpHeaders.AUTHORIZATION, "Bearer " + owner))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].isActive").value(true));
        String tableUpdate = "{\"areaName\":\"Main room\",\"tableCode\":\"T01\",\"capacity\":4,"
            + "\"minPartySize\":1,\"isCombinable\":false,\"isActive\":false}";
        mvc.perform(put(management + "/tables/" + tableId).header(HttpHeaders.AUTHORIZATION, "Bearer " + owner)
            .contentType(MediaType.APPLICATION_JSON).content(tableUpdate))
            .andExpect(status().isOk()).andExpect(jsonPath("$.isActive").value(false));
        mvc.perform(post(approval).header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
            .contentType(MediaType.APPLICATION_JSON).content(approve)).andExpect(status().isConflict());
        mvc.perform(put(management + "/tables/" + tableId).header(HttpHeaders.AUTHORIZATION, "Bearer " + owner)
            .contentType(MediaType.APPLICATION_JSON).content(tableUpdate.replace("\"isActive\":false", "\"isActive\":true")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.isActive").value(true));
        mvc.perform(post(approval).header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
            .contentType(MediaType.APPLICATION_JSON).content(approve)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/restaurants/{slug}", slug)).andExpect(status().isOk());
        mvc.perform(delete(management + "/opening-hours/" + shiftId).header(HttpHeaders.AUTHORIZATION, "Bearer " + owner))
            .andExpect(status().isUnprocessableEntity());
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

    private Restaurant restaurant(String status) {
        var restaurant = new Restaurant();
        restaurant.setName("Auth test fixture");
        restaurant.setSlug("auth-" + UUID.randomUUID());
        restaurant.setAddress("Test address");
        restaurant.setStatus(status);
        restaurant.setSlotStepMinutes(30);
        restaurant.setEstimatedTurnMinutes(90);
        restaurant.setMaxAdvanceDays(30);
        restaurant.setAvgRating(BigDecimal.ZERO);
        restaurant.setConfirmationMode("AUTO");
        restaurant.setDepositPolicy("NONE");
        restaurant.setCreatedAt(new Date());
        restaurant.setUpdatedAt(new Date());
        database.persist(restaurant);
        return restaurant;
    }

    private record Credentials(String email, String password) {}
    private record Registration(String fullName, String email, String password) {}
    private record Booking(long restaurantId, String startsAt, int guestCount, String contactName, String contactPhone) {}
}
