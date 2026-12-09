package com.services.catalog;

import static com.services.catalog.CatalogRules.*;

import java.math.BigDecimal;
import java.security.Principal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import com.entities.Brand;
import com.entities.Restaurant;
import com.entities.RestaurantImage;
import com.entities.RestaurantMember;
import com.entities.User;
import com.repositories.RestaurantRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.Expression;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

@Service
@Transactional(readOnly = true)
public class RestaurantCatalog {
    public record BrandView(long id, String name, String slug, String description, String logoUrl) {}
    public record BrandInput(String name, String slug, String description, String logoUrl) {}
    public record Profile(String name, String slug, Long brandId, String description, String address,
        String district, String city, BigDecimal latitude, BigDecimal longitude, String phone, String cuisineType,
        Long priceMin, Long priceMax, Integer slotStepMinutes, Integer estimatedTurnMinutes, Boolean showTurnLimitNote,
        Integer minAdvanceMinutes, Integer maxAdvanceDays, Integer freeCancelCutoffMinutes, Integer gracePeriodMinutes,
        String confirmationMode, String depositPolicy, Integer depositMinGuests, String depositAmountType, Long depositValue) {}
    public record Search(String q, String city, String district, String cuisineType, Long brandId, Long minPrice,
        Long maxPrice, Double lat, Double lng, Double radiusKm,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime startsAt, Integer guests) {}
    public record BookingOption(OffsetDateTime startsAt) {}
    public record Summary(long id, String name, String slug, String address, String district, String city, String cuisineType,
        Long priceMin, Long priceMax, BigDecimal latitude, BigDecimal longitude, BigDecimal avgRating, int reviewCount,
        BrandView brand, String coverUrl) {}
    public record Details(Summary restaurant, String description, String phone, Integer turnLimitMinutes, List<ImageView> images) {}
    public record Management(long id, String memberRole, String status, String statusReason, Profile profile, List<ImageView> images) {}
    public record ImageView(long id, String imageUrl, String cloudinaryPublicId, String imageType, boolean cover, int sortOrder) {}
    public record ImageInput(String imageUrl, String cloudinaryPublicId, String imageType, boolean cover, int sortOrder) {}

    private final EntityManager database;
    private final RestaurantRepository restaurants;
    private final CatalogAccess access;
    private final DiscoveryAvailability availability;
    private final ObjectMapper json;

    public RestaurantCatalog(EntityManager database, RestaurantRepository restaurants, CatalogAccess access,
            DiscoveryAvailability availability, ObjectMapper json) {
        this.database = database;
        this.restaurants = restaurants;
        this.access = access;
        this.availability = availability;
        this.json = json;
    }

    public List<BrandView> brands() {
        return database.createQuery("select b from Brand b where b.status = 'ACTIVE' order by b.name, b.id", Brand.class)
            .getResultList().stream().map(this::brand).toList();
    }

    public Page<Summary> search(Search filter, int page, int size) {
        require(page >= 0 && size >= 1 && size <= 100, "Invalid pagination settings.");
        require(filter.minPrice() == null || filter.minPrice() >= 0, "Invalid minimum price.");
        require(filter.maxPrice() == null || filter.maxPrice() >= 0, "Invalid maximum price.");
        require(filter.minPrice() == null || filter.maxPrice() == null || filter.minPrice() <= filter.maxPrice(),
            "Invalid price range.");
        require((filter.startsAt() == null) == (filter.guests() == null), "Select both an arrival time and party size.");
        if (filter.guests() != null) require(filter.guests() > 0, "Party size must be greater than zero.");
        Specification<Restaurant> criteria = (root, query, cb) -> cb.equal(root.get("status"), "ACTIVE");
        if (filter.q() != null && !filter.q().isBlank()) {
            String pattern = "%" + text(filter.q(), 200, true).toLowerCase(Locale.ROOT)
                .replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
            criteria = criteria.and((root, query, cb) -> {
                var brand = root.join("brand", jakarta.persistence.criteria.JoinType.LEFT);
                return cb.or(cb.like(cb.lower(root.get("name")), pattern, '!'),
                    cb.like(cb.lower(root.get("address")), pattern, '!'),
                    cb.like(cb.lower(root.get("cuisineType")), pattern, '!'),
                    cb.and(cb.equal(brand.get("status"), "ACTIVE"), cb.like(cb.lower(brand.get("name")), pattern, '!')));
            });
        }
        criteria = criteria.and(matches("city", filter.city())).and(matches("district", filter.district()))
            .and(matches("cuisineType", filter.cuisineType()));
        if (filter.brandId() != null) criteria = criteria.and((root, query, cb) ->
            cb.and(cb.equal(root.get("brand").get("id"), filter.brandId()), cb.equal(root.get("brand").get("status"), "ACTIVE")));
        if (filter.minPrice() != null) criteria = criteria.and((root, query, cb) ->
            cb.ge(cb.coalesce(root.<Long>get("priceMax"), root.<Long>get("priceMin")), filter.minPrice()));
        if (filter.maxPrice() != null) criteria = criteria.and((root, query, cb) ->
            cb.le(cb.coalesce(root.<Long>get("priceMin"), root.<Long>get("priceMax")), filter.maxPrice()));
        if (filter.lat() != null || filter.lng() != null || filter.radiusKm() != null) criteria = criteria.and(nearby(filter));
        if (filter.startsAt() != null) {
            var start = filter.startsAt().atZoneSameInstant(DiscoveryAvailability.BUSINESS_ZONE).toLocalDateTime();
            require(start.getSecond() == 0 && start.getNano() == 0, "Arrival time must be specified in whole minutes.");
            List<Long> matches = availability.matchingRestaurants(start, filter.guests());
            criteria = criteria.and((root, query, cb) -> matches.isEmpty() ? cb.disjunction() : root.get("id").in(matches));
        }
        return restaurants.findAll(criteria, PageRequest.of(page, size, Sort.by(Sort.Order.desc("avgRating"),
            Sort.Order.asc("id")))).map(this::summary);
    }

    public Details details(String slugOrId) {
        var active = restaurants.findBySlugAndStatus(slugOrId, "ACTIVE");
        if (active.isEmpty() && slugOrId.matches("[0-9]{1,19}")) {
            try {
                active = restaurants.findByIdAndStatus(Long.valueOf(slugOrId), "ACTIVE");
            } catch (NumberFormatException ignored) {
                throw missing();
            }
        }
        Restaurant r = active.orElseThrow(CatalogRules::missing);
        return new Details(summary(r), r.getDescription(), r.getPhone(),
            r.isShowTurnLimitNote() ? r.getEstimatedTurnMinutes() : null, images(r.getId()));
    }

    public List<BookingOption> bookingOptions(long id, LocalDate date, int guestCount) {
        access.published(id);
        require(guestCount > 0, "Party size must be greater than zero.");
        return availability.preview(id, date, guestCount).stream().map(time ->
            new BookingOption(time.atZone(DiscoveryAvailability.BUSINESS_ZONE).toOffsetDateTime())).toList();
    }

    public List<Management> ownedRestaurants(Principal principal) {
        long userId = access.user(principal).getId();
        return database.createQuery("""
            select m from RestaurantMember m join fetch m.restaurant where m.user.id = :user
            and m.status = 'ACTIVE' and m.memberRole in ('OWNER', 'STAFF') order by m.restaurant.name, m.restaurant.id
            """, RestaurantMember.class).setParameter("user", userId).getResultList().stream()
            .map(member -> management(member.getRestaurant(), member.getMemberRole())).toList();
    }

    public List<BrandView> managedBrands(Principal principal) {
        return database.createQuery("select b from Brand b where b.user.id = :user and b.status = 'ACTIVE' order by b.name, b.id",
            Brand.class).setParameter("user", access.user(principal).getId()).getResultList().stream().map(this::brand).toList();
    }

    @Transactional
    public BrandView saveBrand(Principal principal, Long id, BrandInput input) {
        User actor = access.user(principal);
        Brand entity = id == null ? new Brand() : database.find(Brand.class, id);
        if (entity == null || id != null && (!entity.getUser().getId().equals(actor.getId())
                || !"ACTIVE".equals(entity.getStatus()))) throw missing();
        String slug = slug(input.slug());
        boolean duplicate = !database.createQuery("""
            select b.id from Brand b where b.slug = :slug and b.id <> :id
            """, Long.class).setParameter("slug", slug).setParameter("id", id == null ? 0L : id)
            .setMaxResults(1).getResultList().isEmpty();
        if (duplicate) throw new ResponseStatusException(HttpStatus.CONFLICT, "The brand URL slug is already in use.");
        entity.setName(text(input.name(), 200, true));
        entity.setSlug(slug);
        entity.setDescription(text(input.description(), 16000, false));
        entity.setLogoUrl(url(input.logoUrl(), false));
        if (id == null) {
            entity.setUser(actor);
            entity.setStatus("ACTIVE");
            entity.setCreatedAt(new Date());
            database.persist(entity);
        }
        return brand(entity);
    }

    @Transactional
    public Management create(Principal principal, Profile input) {
        User actor = access.user(principal);
        if (!"USER".equals(actor.getPlatformRole())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Use a customer account to register a restaurant.");
        }
        Restaurant restaurant = new Restaurant();
        restaurant.setCreatedAt(new Date());
        restaurant.setStatus("PENDING_APPROVAL");
        restaurant.setAvgRating(BigDecimal.ZERO);
        assign(restaurant, input, actor.getId());
        restaurants.save(restaurant);
        database.persist(new RestaurantMember(restaurant, actor, "OWNER", "ACTIVE", new Date()));
        return management(restaurant, "OWNER");
    }

    @Transactional
    public Management update(Principal principal, long id, JsonNode patch) {
        Restaurant restaurant = access.accessible(principal, id, true, true);
        require(patch.isObject(), "Invalid update payload.");
        ObjectNode merged = json.valueToTree(profile(restaurant));
        patch.properties().forEach(entry -> {
            require(merged.has(entry.getKey()), "This field cannot be updated: " + entry.getKey());
            merged.set(entry.getKey(), entry.getValue());
        });
        Profile input;
        try {
            input = json.treeToValue(merged, Profile.class);
        } catch (RuntimeException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid value in the update.");
        }
        assign(restaurant, input, access.user(principal).getId());
        return management(restaurant, "OWNER");
    }

    @Transactional
    public Management resubmit(Principal principal, long id) {
        Restaurant r = access.accessible(principal, id, true, true);
        if (!"REJECTED".equals(r.getStatus())) throw new ResponseStatusException(HttpStatus.CONFLICT,
            "Only rejected profiles can be resubmitted.");
        r.setStatus("PENDING_APPROVAL");
        r.setStatusReason(null);
        r.setUpdatedAt(new Date());
        return management(r, "OWNER");
    }

    public List<ImageView> managedImages(Principal principal, long id) {
        access.accessible(principal, id, true, false);
        return images(id);
    }

    @Transactional
    public ImageView saveImage(Principal principal, long id, Long imageId, ImageInput input) {
        Restaurant restaurant = access.accessible(principal, id, true, true);
        RestaurantImage image = imageId == null ? new RestaurantImage() : image(id, imageId);
        image.setRestaurant(restaurant);
        image.setImageUrl(url(input.imageUrl(), true));
        image.setCloudinaryPublicId(text(input.cloudinaryPublicId(), 255, false));
        image.setImageType(option(input.imageType(), Set.of("COVER", "SPACE", "MENU", "FOOD")));
        require(input.sortOrder() >= 0, "Image sort order must be zero or greater.");
        image.setSortOrder(input.sortOrder());
        if (input.cover()) imageEntities(id).forEach(previous -> previous.setIsCover(false));
        image.setIsCover(input.cover());
        if (imageId == null) {
            image.setCreatedAt(new Date());
            database.persist(image);
        }
        return imageView(image);
    }

    @Transactional
    public void deleteImage(Principal principal, long id, long imageId) {
        access.accessible(principal, id, true, true);
        database.remove(image(id, imageId));
    }

    private void assign(Restaurant r, Profile input, long actorId) {
        String slug = slug(input.slug());
        if (restaurants.existsBySlugAndIdNot(slug, r.getId() == null ? 0L : r.getId())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The restaurant URL slug is already in use.");
        }
        // Active owners of a branch may edit its profile even when the chain has another owner.
        Long currentBrand = r.getBrand() == null ? null : r.getBrand().getId();
        if (!java.util.Objects.equals(input.brandId(), currentBrand)) {
            Brand brand = input.brandId() == null ? null : database.find(Brand.class, input.brandId());
            require(input.brandId() == null || brand != null && "ACTIVE".equals(brand.getStatus())
                && brand.getUser().getId().equals(actorId), "You can only link a brand you own.");
            r.setBrand(brand);
        }
        r.setName(text(input.name(), 200, true));
        r.setSlug(slug);
        r.setAddress(text(input.address(), 255, true));
        r.setDescription(text(input.description(), 16000, false));
        r.setDistrict(text(input.district(), 100, false));
        r.setCity(text(input.city(), 100, false));
        r.setCuisineType(text(input.cuisineType(), 100, false));
        r.setPhone(text(input.phone(), 20, false));
        require((input.latitude() == null) == (input.longitude() == null), "Enter both latitude and longitude.");
        r.setLatitude(coordinate(input.latitude(), 90));
        r.setLongitude(coordinate(input.longitude(), 180));
        require((input.priceMin() == null || input.priceMin() >= 0) && (input.priceMax() == null || input.priceMax() >= 0)
            && (input.priceMin() == null || input.priceMax() == null || input.priceMin() <= input.priceMax()), "Invalid price range.");
        r.setPriceMin(input.priceMin());
        r.setPriceMax(input.priceMax());
        int step = setting(input.slotStepMinutes(), 30, 15, 30);
        require(step == 15 || step == 30, "The booking slot interval must be 15 or 30 minutes.");
        r.setSlotStepMinutes(step);
        r.setEstimatedTurnMinutes(setting(input.estimatedTurnMinutes(), 90, 1, 1440));
        r.setShowTurnLimitNote(Boolean.TRUE.equals(input.showTurnLimitNote()));
        r.setMinAdvanceMinutes(setting(input.minAdvanceMinutes(), 30, 0, 525600));
        r.setMaxAdvanceDays(setting(input.maxAdvanceDays(), 30, 1, 365));
        r.setFreeCancelCutoffMinutes(setting(input.freeCancelCutoffMinutes(), 120, 0, 525600));
        r.setGracePeriodMinutes(setting(input.gracePeriodMinutes(), 15, 0, 1440));
        r.setConfirmationMode(option(input.confirmationMode() == null ? "AUTO" : input.confirmationMode(), Set.of("AUTO", "MANUAL")));
        String policy = option(input.depositPolicy() == null ? "NONE" : input.depositPolicy(),
            Set.of("NONE", "LARGE_PARTY", "ALWAYS", "PREORDER_ONLY"));
        require(!"LARGE_PARTY".equals(policy) || input.depositMinGuests() != null && input.depositMinGuests() >= 1,
            "Enter the minimum party size for a deposit.");
        String amountType = input.depositAmountType();
        Long amount = input.depositValue();
        if (amountType != null) option(amountType, Set.of("FIXED_ORDER", "PER_GUEST", "PREORDER_PERCENT"));
        require((amountType == null) == (amount == null)
            && (amount == null || amount > 0 && (!"PREORDER_PERCENT".equals(amountType) || amount <= 100))
            && ("NONE".equals(policy) || amount != null), "Invalid deposit amount.");
        r.setDepositPolicy(policy);
        r.setDepositMinGuests("LARGE_PARTY".equals(policy) ? input.depositMinGuests() : null);
        r.setDepositAmountType(amountType);
        r.setDepositValue(amount);
        r.setUpdatedAt(new Date());
    }

    private BigDecimal coordinate(BigDecimal value, int max) {
        require(value == null || value.abs().compareTo(BigDecimal.valueOf(max)) <= 0, "Invalid coordinates.");
        return value == null ? null : value.setScale(8, java.math.RoundingMode.HALF_UP);
    }

    private int setting(Integer value, int fallback, int min, int max) {
        require(value == null || value >= min && value <= max, "A booking setting is out of range.");
        return value == null ? fallback : value;
    }

    private Specification<Restaurant> matches(String field, String value) {
        return (root, query, cb) -> value == null || value.isBlank() ? cb.conjunction() :
            cb.equal(cb.lower(root.get(field)), value.strip().toLowerCase(Locale.ROOT));
    }

    private Specification<Restaurant> nearby(Search filter) {
        Double lat = filter.lat(), lng = filter.lng(), radius = filter.radiusKm();
        require(lat != null && lng != null && Math.abs(lat) <= 90 && Math.abs(lng) <= 180
            && (radius == null || radius > 0 && radius <= 200), "Invalid coordinates or search radius.");
        double threshold = Math.cos((radius == null ? 5 : radius) / 6371.0088);
        return (root, query, cb) -> {
            Expression<Double> latitude = cb.function("radians", Double.class, root.get("latitude"));
            Expression<Double> longitude = cb.function("radians", Double.class, root.get("longitude"));
            Expression<Double> delta = cb.diff(longitude, Math.toRadians(lng));
            Expression<Double> cosine = cb.sum(
                cb.prod(cb.function("sin", Double.class, latitude), Math.sin(Math.toRadians(lat))),
                cb.prod(cb.prod(cb.function("cos", Double.class, latitude), Math.cos(Math.toRadians(lat))),
                    cb.function("cos", Double.class, delta)));
            return cb.ge(cosine, threshold);
        };
    }

    private BrandView brand(Brand brand) {
        return new BrandView(brand.getId(), brand.getName(), brand.getSlug(), brand.getDescription(), brand.getLogoUrl());
    }

    private Summary summary(Restaurant r) {
        String cover = database.createQuery("""
            select i.imageUrl from RestaurantImage i where i.restaurant.id = :id
            order by i.isCover desc, i.sortOrder, i.id
            """, String.class).setParameter("id", r.getId()).setMaxResults(1).getSingleResultOrNull();
        BrandView brand = r.getBrand() != null && "ACTIVE".equals(r.getBrand().getStatus()) ? brand(r.getBrand()) : null;
        return new Summary(r.getId(), r.getName(), r.getSlug(), r.getAddress(), r.getDistrict(), r.getCity(), r.getCuisineType(),
            r.getPriceMin(), r.getPriceMax(), r.getLatitude(), r.getLongitude(), r.getAvgRating(), r.getReviewCount(), brand, cover);
    }

    private Profile profile(Restaurant r) {
        return new Profile(r.getName(), r.getSlug(), r.getBrand() == null ? null : r.getBrand().getId(), r.getDescription(),
            r.getAddress(), r.getDistrict(), r.getCity(), r.getLatitude(), r.getLongitude(), r.getPhone(), r.getCuisineType(),
            r.getPriceMin(), r.getPriceMax(), r.getSlotStepMinutes(), r.getEstimatedTurnMinutes(), r.isShowTurnLimitNote(),
            r.getMinAdvanceMinutes(), r.getMaxAdvanceDays(), r.getFreeCancelCutoffMinutes(), r.getGracePeriodMinutes(),
            r.getConfirmationMode(), r.getDepositPolicy(), r.getDepositMinGuests(), r.getDepositAmountType(), r.getDepositValue());
    }

    private Management management(Restaurant r, String role) {
        return new Management(r.getId(), role, r.getStatus(), r.getStatusReason(), profile(r), images(r.getId()));
    }

    private List<RestaurantImage> imageEntities(long id) {
        return database.createQuery("""
            select i from RestaurantImage i where i.restaurant.id = :id order by i.isCover desc, i.sortOrder, i.id
            """, RestaurantImage.class).setParameter("id", id).getResultList();
    }

    private List<ImageView> images(long id) {
        return imageEntities(id).stream().map(this::imageView).toList();
    }

    private ImageView imageView(RestaurantImage image) {
        return new ImageView(image.getId(), image.getImageUrl(), image.getCloudinaryPublicId(), image.getImageType(),
            image.isIsCover(), image.getSortOrder());
    }

    private RestaurantImage image(long id, long imageId) {
        RestaurantImage image = database.find(RestaurantImage.class, imageId);
        if (image == null || image.getRestaurant().getId() != id) throw missing();
        return image;
    }
}
