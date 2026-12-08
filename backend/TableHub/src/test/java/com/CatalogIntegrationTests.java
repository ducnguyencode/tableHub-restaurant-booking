package com;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.security.Principal;
import java.sql.Time;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Date;
import java.util.List;
import java.util.UUID;

import com.entities.DiningTable;
import com.entities.OpeningHour;
import com.entities.Reservation;
import com.entities.ReservationTable;
import com.entities.Restaurant;
import com.entities.RestaurantMember;
import com.entities.SpecialSchedule;
import com.entities.User;
import com.services.catalog.MenuCatalog;
import com.services.catalog.MenuCatalog.*;
import com.services.catalog.RestaurantCatalog;
import com.services.catalog.RestaurantCatalog.*;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@Transactional
class CatalogIntegrationTests {
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    @Autowired RestaurantCatalog restaurants;
    @Autowired MenuCatalog menus;
    @Autowired EntityManager database;
    @Autowired ObjectMapper json;
    @Autowired WebApplicationContext webApplication;

    @Test
    void ownersCanEditOnlyTheirRestaurantAndStaffCanOnlyChangeStock() throws Exception {
        MockMvcBuilders.webAppContextSetup(webApplication).build()
            .perform(get("/api/v1/management/restaurants")).andExpect(status().isUnauthorized());
        Principal owner = account();
        Principal outsider = account();
        long id = restaurant(owner);
        long otherId = restaurant(outsider);
        assertEquals("PENDING_APPROVAL", restaurants.ownedRestaurants(owner).getFirst().status());
        var edited = restaurants.update(owner, id, json.readTree("{\"phone\":\"0123456789\"}"));
        assertEquals("0123456789", edited.profile().phone());
        assertEquals("Ho Chi Minh City", edited.profile().address());
        database.find(Restaurant.class, id).setStatus("REJECTED");
        assertEquals("PENDING_APPROVAL", restaurants.resubmit(owner, id).status());
        assertEquals(HttpStatus.NOT_FOUND, assertThrows(ResponseStatusException.class,
            () -> restaurants.details(Long.toString(id))).getStatusCode());
        database.persist(new RestaurantMember(database.find(Restaurant.class, id),
            database.find(User.class, Long.valueOf(outsider.getName())), "STAFF", "ACTIVE", new Date()));
        long categoryId = menus.saveCategory(owner, id, null, new CategoryInput("Main courses", 0, true)).id();
        long otherCategory = menus.saveCategory(outsider, otherId, null, new CategoryInput("Other dishes", 0, true)).id();
        long itemId = menus.saveItem(owner, id, null,
            new ItemInput(categoryId, "Dish", null, 50000L, null, false, true, "AVAILABLE")).id();
        assertEquals("OUT_OF_STOCK", menus.changeStock(outsider, id, itemId, "OUT_OF_STOCK").status());
        assertEquals(HttpStatus.NOT_FOUND, assertThrows(ResponseStatusException.class, () ->
            menus.saveItem(owner, id, null, new ItemInput(otherCategory, "Dish", null, 50000L, null, false, true, "AVAILABLE")))
            .getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class,
            () -> restaurants.update(outsider, id, json.readTree("{\"phone\":\"0123456789\"}"))).getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class,
            () -> menus.hideItem(outsider, id, itemId)).getStatusCode());
    }

    @Test
    void filtersPublishedRestaurantsByBookableTimeAndOffersByArrival() throws Exception {
        Principal owner = account();
        long id = restaurant(owner);
        Restaurant restaurant = database.find(Restaurant.class, id);
        restaurant.setStatus("ACTIVE");
        LocalDate date = LocalDate.now(BUSINESS_ZONE).plusDays(2);
        database.persist(new OpeningHour(restaurant, date.getDayOfWeek().getValue(),
            Time.valueOf("12:00:00"), Time.valueOf("15:00:00")));
        DiningTable table = new DiningTable(restaurant, "T1", 2, 4, false, 0, 0, true);
        database.persist(table);
        database.flush();
        var arrival = date.atTime(13, 0).atZone(BUSINESS_ZONE).toOffsetDateTime();
        var slots = restaurants.bookingOptions(id, date, 2);
        assertTrue(slots.stream().anyMatch(slot -> slot.startsAt().isEqual(arrival)));
        assertTrue(restaurants.bookingOptions(id, date, 1).isEmpty());

        var search = new Search(null, null, null, null, null, null, null, 10.77, 106.70, 3.0, arrival, 2);
        assertTrue(restaurants.search(search, 0, 100).stream().anyMatch(row -> row.id() == id));
        MockMvcBuilders.webAppContextSetup(webApplication).build().perform(get("/api/v1/restaurants")
            .param("q", restaurant.getName()).param("startsAt", arrival.toString()).param("guests", "2"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.content[?(@.id == " + id + ")]").isNotEmpty());
        Date now = new Date();
        Reservation booking = new Reservation(restaurant, UUID.randomUUID().toString(), UUID.randomUUID().toString(),
            "ONLINE", 2, Timestamp.valueOf(arrival.toLocalDateTime()), Timestamp.valueOf(arrival.plusMinutes(90).toLocalDateTime()),
            "CONFIRMED", 0, 0, now, now);
        database.persist(booking);
        ReservationTable allocation = new ReservationTable();
        allocation.setReservation(booking);
        allocation.setDiningTable(table);
        database.persist(allocation);
        database.flush();
        assertFalse(restaurants.bookingOptions(id, date, 2).stream().anyMatch(slot -> slot.startsAt().isEqual(arrival)));
        booking.setStatus("CANCELLED");
        database.flush();
        assertTrue(restaurants.bookingOptions(id, date, 2).stream().anyMatch(slot -> slot.startsAt().isEqual(arrival)));
        database.persist(new SpecialSchedule(restaurant, java.sql.Date.valueOf(date), true, false));
        database.flush();
        assertTrue(restaurants.bookingOptions(id, date, 2).isEmpty());
        assertFalse(restaurants.search(search, 0, 100).stream().anyMatch(row -> row.id() == id));

        menus.saveOffer(owner, id, null, new OfferInput("Lunch offer", null, "DISCOUNT_PERCENT", 10L,
            List.of(date.getDayOfWeek().getValue()), LocalTime.of(12, 0), LocalTime.of(14, 0), 2, date, date, true));
        assertEquals(1, menus.publicOffers(id, arrival, 2).size());
        assertTrue(menus.publicOffers(id, arrival.plusHours(1), 2).isEmpty());
        assertTrue(menus.publicOffers(id, arrival, 1).isEmpty());
    }

    private Principal account() {
        Date now = new Date();
        User user = new User("Test user", UUID.randomUUID() + "@example.test", "unused", "USER", "ACTIVE", 0, false, now, now);
        database.persist(user);
        return () -> user.getId().toString();
    }

    private long restaurant(Principal owner) {
        Profile profile = json.treeToValue(json.readTree("""
            {
                "name": "TableHub integration",
                "slug": "test-%s",
                "address": "Ho Chi Minh City",
                "latitude": 10.77,
                "longitude": 106.70
            }
            """.formatted(UUID.randomUUID())), Profile.class);
        return restaurants.create(owner, profile).id();
    }
}
