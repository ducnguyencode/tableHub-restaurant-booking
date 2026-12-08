package com.controllers.user;

import java.security.Principal;
import java.util.List;

import com.services.catalog.CloudinaryImages;
import com.services.catalog.RestaurantCatalog;
import com.services.catalog.RestaurantCatalog.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping("/api/v1/management")
public class RestaurantManagementController {
    private final RestaurantCatalog catalog;
    private final CloudinaryImages uploads;

    public RestaurantManagementController(RestaurantCatalog catalog, CloudinaryImages uploads) {
        this.catalog = catalog;
        this.uploads = uploads;
    }

    @GetMapping("/restaurants")
    public List<Management> restaurants(Principal principal) {
        return catalog.ownedRestaurants(principal);
    }

    @PatchMapping("/restaurants/{id}")
    public Management edit(Principal principal, @PathVariable long id, @RequestBody JsonNode patch) {
        return catalog.update(principal, id, patch);
    }

    @PostMapping("/restaurants/{id}/resubmit")
    public Management resubmit(Principal principal, @PathVariable long id) {
        return catalog.resubmit(principal, id);
    }

    @GetMapping("/brands")
    public List<BrandView> brands(Principal principal) {
        return catalog.managedBrands(principal);
    }

    @PostMapping("/brands")
    @ResponseStatus(HttpStatus.CREATED)
    public BrandView createBrand(Principal principal, @RequestBody BrandInput input) {
        return catalog.saveBrand(principal, null, input);
    }

    @PutMapping("/brands/{id}")
    public BrandView editBrand(Principal principal, @PathVariable long id, @RequestBody BrandInput input) {
        return catalog.saveBrand(principal, id, input);
    }

    @GetMapping("/restaurants/{id}/images")
    public List<ImageView> images(Principal principal, @PathVariable long id) {
        return catalog.managedImages(principal, id);
    }

    @PostMapping(value = "/restaurants/{id}/images/upload", consumes = "multipart/form-data")
    @ResponseStatus(HttpStatus.CREATED)
    public ImageView upload(Principal principal, @PathVariable long id, @RequestParam MultipartFile file,
            @RequestParam String imageType, @RequestParam(defaultValue = "false") boolean cover,
            @RequestParam(defaultValue = "0") int sortOrder) {
        return uploads.upload(principal, id, file, imageType, cover, sortOrder);
    }

    @PostMapping("/restaurants/{id}/images")
    @ResponseStatus(HttpStatus.CREATED)
    public ImageView addImage(Principal principal, @PathVariable long id, @RequestBody ImageInput input) {
        return catalog.saveImage(principal, id, null, input);
    }

    @PutMapping("/restaurants/{id}/images/{imageId}")
    public ImageView editImage(Principal principal, @PathVariable long id, @PathVariable long imageId,
            @RequestBody ImageInput input) {
        return catalog.saveImage(principal, id, imageId, input);
    }

    @DeleteMapping("/restaurants/{id}/images/{imageId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteImage(Principal principal, @PathVariable long id, @PathVariable long imageId) {
        catalog.deleteImage(principal, id, imageId);
    }
}
