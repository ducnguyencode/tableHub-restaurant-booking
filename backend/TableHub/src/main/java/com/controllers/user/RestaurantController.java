package com.controllers.user;

import java.security.Principal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

import com.services.catalog.MenuCatalog;
import com.services.catalog.MenuCatalog.Menu;
import com.services.catalog.MenuCatalog.Offer;
import com.services.catalog.RestaurantCatalog;
import com.services.catalog.RestaurantCatalog.*;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping({"/api/v1", "/api"})
public class RestaurantController {
    private final RestaurantCatalog catalog;
    private final MenuCatalog menus;

    public RestaurantController(RestaurantCatalog catalog, MenuCatalog menus) {
        this.catalog = catalog;
        this.menus = menus;
    }

    public record RestaurantPage(List<Summary> content, int number, int totalPages, long totalElements) {}

    @GetMapping("/brands")
    public List<BrandView> brands() {
        return catalog.brands();
    }

    @GetMapping("/restaurants")
    public RestaurantPage restaurants(@ModelAttribute Search search, @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "12") int size) {
        var matches = catalog.search(search, page, size);
        return new RestaurantPage(matches.getContent(), matches.getNumber(), matches.getTotalPages(), matches.getTotalElements());
    }

    @GetMapping("/restaurants/{slugOrId}")
    public Details details(@PathVariable String slugOrId) {
        return catalog.details(slugOrId);
    }

    @GetMapping("/restaurants/{id}/menu")
    public Menu menu(@PathVariable long id) {
        return menus.publicMenu(id);
    }

    @GetMapping("/restaurants/{id}/booking-options")
    public List<BookingOption> bookingOptions(@PathVariable long id,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date, @RequestParam int guestCount) {
        return catalog.bookingOptions(id, date, guestCount);
    }

    @GetMapping("/restaurants/{id}/promotions")
    public List<Offer> promotions(@PathVariable long id,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime startsAt,
            @RequestParam(required = false) Integer guests) {
        return menus.publicOffers(id, startsAt, guests);
    }

    @PostMapping("/restaurants")
    @ResponseStatus(HttpStatus.CREATED)
    public Management register(Principal principal, @RequestBody Profile input) {
        return catalog.create(principal, input);
    }
}
