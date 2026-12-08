package com.controllers.user;

import java.security.Principal;
import java.util.List;

import com.services.catalog.MenuCatalog;
import com.services.catalog.MenuCatalog.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/management/restaurants/{id}")
public class MenuManagementController {
    private final MenuCatalog catalog;

    public MenuManagementController(MenuCatalog catalog) {
        this.catalog = catalog;
    }

    public record Stock(String status) {}

    @GetMapping("/menu")
    public Menu menu(Principal principal, @PathVariable long id) {
        return catalog.managedMenu(principal, id);
    }

    @GetMapping("/menu-categories")
    public List<Category> categories(Principal principal, @PathVariable long id) {
        return catalog.managedMenu(principal, id).categories();
    }

    @PostMapping("/menu-categories")
    @ResponseStatus(HttpStatus.CREATED)
    public Category addCategory(Principal principal, @PathVariable long id, @RequestBody CategoryInput input) {
        return catalog.saveCategory(principal, id, null, input);
    }

    @PutMapping("/menu-categories/{categoryId}")
    public Category editCategory(Principal principal, @PathVariable long id, @PathVariable long categoryId,
            @RequestBody CategoryInput input) {
        return catalog.saveCategory(principal, id, categoryId, input);
    }

    @DeleteMapping("/menu-categories/{categoryId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deactivateCategory(Principal principal, @PathVariable long id, @PathVariable long categoryId) {
        catalog.deactivateCategory(principal, id, categoryId);
    }

    @GetMapping("/menu-items")
    public List<Item> items(Principal principal, @PathVariable long id) {
        return catalog.managedMenu(principal, id).items();
    }

    @PostMapping("/menu-items")
    @ResponseStatus(HttpStatus.CREATED)
    public Item addItem(Principal principal, @PathVariable long id, @RequestBody ItemInput input) {
        return catalog.saveItem(principal, id, null, input);
    }

    @PutMapping("/menu-items/{itemId}")
    public Item editItem(Principal principal, @PathVariable long id, @PathVariable long itemId, @RequestBody ItemInput input) {
        return catalog.saveItem(principal, id, itemId, input);
    }

    @PatchMapping("/menu-items/{itemId}/stock")
    public Item stock(Principal principal, @PathVariable long id, @PathVariable long itemId, @RequestBody Stock input) {
        return catalog.changeStock(principal, id, itemId, input.status());
    }

    @DeleteMapping("/menu-items/{itemId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void hideItem(Principal principal, @PathVariable long id, @PathVariable long itemId) {
        catalog.hideItem(principal, id, itemId);
    }

    @GetMapping("/promotions")
    public List<Offer> promotions(Principal principal, @PathVariable long id) {
        return catalog.managedOffers(principal, id);
    }

    @PostMapping("/promotions")
    @ResponseStatus(HttpStatus.CREATED)
    public Offer addPromotion(Principal principal, @PathVariable long id, @RequestBody OfferInput input) {
        return catalog.saveOffer(principal, id, null, input);
    }

    @PutMapping("/promotions/{promotionId}")
    public Offer editPromotion(Principal principal, @PathVariable long id, @PathVariable long promotionId,
            @RequestBody OfferInput input) {
        return catalog.saveOffer(principal, id, promotionId, input);
    }

    @DeleteMapping("/promotions/{promotionId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deactivatePromotion(Principal principal, @PathVariable long id, @PathVariable long promotionId) {
        catalog.deactivateOffer(principal, id, promotionId);
    }
}
