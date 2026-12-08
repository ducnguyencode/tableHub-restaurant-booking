package com.services.catalog;

import static com.services.catalog.CatalogRules.*;

import java.security.Principal;
import java.sql.Time;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import com.entities.MenuCategory;
import com.entities.MenuItem;
import com.entities.Promotion;
import com.entities.Restaurant;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class MenuCatalog {
    private static final Set<String> ITEM_STATES = Set.of("AVAILABLE", "OUT_OF_STOCK", "HIDDEN");

    public record Category(long id, String name, int sortOrder, boolean active) {}
    public record CategoryInput(String name, int sortOrder, Boolean active) {}
    public record Item(long id, long categoryId, String name, String description, long price, String imageUrl,
        boolean signature, boolean availablePreorder, String status) {}
    public record ItemInput(Long categoryId, String name, String description, Long price, String imageUrl,
        boolean signature, boolean availablePreorder, String status) {}
    public record Menu(List<Category> categories, List<Item> items) {}
    public record Offer(long id, String title, String description, String promoType, long discountValue,
        List<Integer> applicableDays, LocalTime startTime, LocalTime endTime, Integer minGuests,
        LocalDate validFrom, LocalDate validUntil, boolean active) {}
    public record OfferInput(String title, String description, String promoType, Long discountValue,
        List<Integer> applicableDays, LocalTime startTime, LocalTime endTime, Integer minGuests,
        LocalDate validFrom, LocalDate validUntil, Boolean active) {}

    private final EntityManager database;
    private final CatalogAccess access;

    public MenuCatalog(EntityManager database, CatalogAccess access) {
        this.database = database;
        this.access = access;
    }

    public Menu publicMenu(long id) {
        access.published(id);
        return menu(id, true);
    }

    public Menu managedMenu(Principal principal, long id) {
        access.accessible(principal, id, false, false);
        return menu(id, false);
    }

    private Menu menu(long id, boolean published) {
        var categories = database.createQuery("""
            select c from MenuCategory c where c.restaurant.id = :id
            and (:published = false or c.isActive = true) order by c.sortOrder, c.id
            """, MenuCategory.class).setParameter("id", id).setParameter("published", published)
            .getResultList().stream().map(this::category).toList();
        var items = database.createQuery("""
            select i from MenuItem i join fetch i.menuCategory c where i.restaurant.id = :id
            and c.restaurant.id = :id and (:published = false or (c.isActive = true and i.status <> 'HIDDEN'))
            order by c.sortOrder, c.id, i.id
            """, MenuItem.class).setParameter("id", id).setParameter("published", published)
            .getResultList().stream().map(this::item).toList();
        return new Menu(categories, items);
    }

    @Transactional
    public Category saveCategory(Principal principal, long id, Long categoryId, CategoryInput input) {
        var restaurant = access.accessible(principal, id, true, true);
        var category = categoryId == null ? new MenuCategory() : findCategory(id, categoryId);
        require(input.sortOrder() >= 0, "Sort order must be zero or greater.");
        category.setRestaurant(restaurant);
        category.setName(text(input.name(), 150, true));
        category.setSortOrder(input.sortOrder());
        category.setIsActive(input.active() == null || input.active());
        if (categoryId == null) database.persist(category);
        return category(category);
    }

    @Transactional
    public void deactivateCategory(Principal principal, long id, long categoryId) {
        access.accessible(principal, id, true, true);
        findCategory(id, categoryId).setIsActive(false);
    }

    @Transactional
    public Item saveItem(Principal principal, long id, Long itemId, ItemInput input) {
        Restaurant restaurant = access.accessible(principal, id, true, true);
        MenuItem item = itemId == null ? new MenuItem() : findItem(id, itemId);
        require(input.categoryId() != null, "Select a menu category.");
        item.setMenuCategory(findCategory(id, input.categoryId()));
        item.setRestaurant(restaurant);
        item.setName(text(input.name(), 200, true));
        item.setDescription(text(input.description(), 16000, false));
        require(input.price() != null && input.price() >= 0, "Invalid dish price.");
        item.setPrice(input.price());
        item.setImageUrl(url(input.imageUrl(), false));
        item.setIsSignature(input.signature());
        item.setIsAvailablePreorder(input.availablePreorder());
        item.setStatus(option(input.status() == null ? "AVAILABLE" : input.status(), ITEM_STATES));
        if (itemId == null) {
            item.setCreatedAt(new Date());
            database.persist(item);
        }
        return item(item);
    }

    @Transactional
    public Item changeStock(Principal principal, long id, long itemId, String status) {
        access.accessible(principal, id, false, true);
        MenuItem item = findItem(id, itemId);
        require(!"HIDDEN".equals(item.getStatus()), "This dish is hidden.");
        item.setStatus(option(status, Set.of("AVAILABLE", "OUT_OF_STOCK")));
        return item(item);
    }

    @Transactional
    public void hideItem(Principal principal, long id, long itemId) {
        access.accessible(principal, id, true, true);
        findItem(id, itemId).setStatus("HIDDEN");
    }

    public List<Offer> publicOffers(long id, OffsetDateTime startsAt, Integer guests) {
        access.published(id);
        require((startsAt == null) == (guests == null) && (guests == null || guests > 0),
            "Select an arrival time and a valid party size.");
        ZonedDateTime arrival = startsAt == null ? null : startsAt.atZoneSameInstant(DiscoveryAvailability.BUSINESS_ZONE);
        LocalDate today = LocalDate.now(DiscoveryAvailability.BUSINESS_ZONE);
        return offers(id).stream().filter(Offer::active)
            .filter(offer -> arrival == null
                ? offer.validUntil() == null || !today.isAfter(offer.validUntil())
                : applies(offer, arrival, guests))
            .toList();
    }

    public List<Offer> managedOffers(Principal principal, long id) {
        access.accessible(principal, id, true, false);
        return offers(id);
    }

    @Transactional
    public Offer saveOffer(Principal principal, long id, Long promotionId, OfferInput input) {
        var restaurant = access.accessible(principal, id, true, true);
        Promotion offer = promotionId == null ? new Promotion() : findOffer(id, promotionId);
        String type = option(input.promoType(), Set.of("DISCOUNT_PERCENT", "DISCOUNT_FIXED", "FREE_ITEM"));
        long value = input.discountValue() == null ? 0 : input.discountValue();
        require(switch (type) {
            case "DISCOUNT_PERCENT" -> value > 0 && value <= 100;
            case "DISCOUNT_FIXED" -> value > 0;
            default -> value == 0;
        }, "Invalid offer value.");
        List<Integer> days = input.applicableDays() == null ? List.of() : input.applicableDays();
        require(days.stream().allMatch(day -> day != null && day >= 1 && day <= 7), "Invalid day of the week.");
        require(input.minGuests() == null || input.minGuests() >= 1, "The minimum party size must be greater than zero.");
        require(input.validFrom() == null || input.validUntil() == null || !input.validFrom().isAfter(input.validUntil()),
            "The offer end date cannot be before its start date.");
        require(input.startTime() == null && input.endTime() == null ||
            input.startTime() != null && input.endTime() != null && input.startTime().isBefore(input.endTime())
                && input.startTime().getNano() == 0 && input.endTime().getNano() == 0,
            "Enter a valid offer time range within one day.");
        offer.setRestaurant(restaurant);
        offer.setTitle(text(input.title(), 200, true));
        offer.setDescription(text(input.description(), 16000, false));
        offer.setPromoType(type);
        offer.setDiscountValue(value);
        offer.setApplicableDays(days.isEmpty() ? null : days.stream().distinct().sorted()
            .map(String::valueOf).collect(Collectors.joining(",")));
        offer.setMinGuests(input.minGuests() == null ? 1 : input.minGuests());
        offer.setStartTime(input.startTime() == null ? null : Time.valueOf(input.startTime()));
        offer.setEndTime(input.endTime() == null ? null : Time.valueOf(input.endTime()));
        offer.setValidFrom(input.validFrom() == null ? null : java.sql.Date.valueOf(input.validFrom()));
        offer.setValidUntil(input.validUntil() == null ? null : java.sql.Date.valueOf(input.validUntil()));
        offer.setIsActive(input.active() == null || input.active());
        if (promotionId == null) database.persist(offer);
        return offer(offer);
    }

    @Transactional
    public void deactivateOffer(Principal principal, long id, long promotionId) {
        access.accessible(principal, id, true, true);
        findOffer(id, promotionId).setIsActive(false);
    }

    private boolean applies(Offer offer, ZonedDateTime arrival, int guests) {
        LocalDate date = arrival.toLocalDate();
        LocalTime time = arrival.toLocalTime();
        return (offer.minGuests() == null || guests >= offer.minGuests())
            && (offer.validFrom() == null || !date.isBefore(offer.validFrom()))
            && (offer.validUntil() == null || !date.isAfter(offer.validUntil()))
            && (offer.applicableDays().isEmpty() || offer.applicableDays().contains(arrival.getDayOfWeek().getValue()))
            && (offer.startTime() == null || !time.isBefore(offer.startTime()))
            && (offer.endTime() == null || time.isBefore(offer.endTime()));
    }

    private List<Offer> offers(long id) {
        return database.createQuery("select p from Promotion p where p.restaurant.id = :id order by p.id desc", Promotion.class)
            .setParameter("id", id).getResultList().stream().map(this::offer).toList();
    }

    private MenuCategory findCategory(long id, long categoryId) {
        MenuCategory category = database.find(MenuCategory.class, categoryId);
        if (category == null || category.getRestaurant().getId() != id) throw missing();
        return category;
    }

    private MenuItem findItem(long id, long itemId) {
        MenuItem item = database.find(MenuItem.class, itemId);
        if (item == null || item.getRestaurant().getId() != id) throw missing();
        return item;
    }

    private Promotion findOffer(long id, long offerId) {
        Promotion offer = database.find(Promotion.class, offerId);
        if (offer == null || offer.getRestaurant().getId() != id) throw missing();
        return offer;
    }

    private Category category(MenuCategory category) {
        return new Category(category.getId(), category.getName(), category.getSortOrder(), category.isIsActive());
    }

    private Item item(MenuItem item) {
        return new Item(item.getId(), item.getMenuCategory().getId(), item.getName(), item.getDescription(), item.getPrice(),
            item.getImageUrl(), item.isIsSignature(), item.isIsAvailablePreorder(), item.getStatus());
    }

    private Offer offer(Promotion offer) {
        List<Integer> days = offer.getApplicableDays() == null || offer.getApplicableDays().isBlank()
            ? List.of() : Arrays.stream(offer.getApplicableDays().split(",")).map(String::strip).map(Integer::valueOf).toList();
        return new Offer(offer.getId(), offer.getTitle(), offer.getDescription(), offer.getPromoType(), offer.getDiscountValue(),
            days, localTime(offer.getStartTime()), localTime(offer.getEndTime()), offer.getMinGuests(),
            localDate(offer.getValidFrom()), localDate(offer.getValidUntil()), offer.isIsActive());
    }

    private LocalTime localTime(Date value) {
        return value == null ? null : new Time(value.getTime()).toLocalTime();
    }

    private LocalDate localDate(Date value) {
        return value == null ? null : new java.sql.Date(value.getTime()).toLocalDate();
    }
}
