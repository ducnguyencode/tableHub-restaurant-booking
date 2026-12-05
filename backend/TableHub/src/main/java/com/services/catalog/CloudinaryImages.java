package com.services.catalog;

import static com.services.catalog.CatalogRules.require;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.Principal;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Set;
import java.util.TreeMap;

import com.services.catalog.RestaurantCatalog.ImageInput;
import com.services.catalog.RestaurantCatalog.ImageView;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;

@Service
public class CloudinaryImages {
    private final RestaurantCatalog catalog;
    private final String cloud;
    private final String key;
    private final String secret;
    private final RestClient client;

    public CloudinaryImages(RestaurantCatalog catalog, @Value("${CLOUDINARY_CLOUD_NAME:}") String cloud,
            @Value("${CLOUDINARY_API_KEY:}") String key, @Value("${CLOUDINARY_API_SECRET:}") String secret) {
        this.catalog = catalog;
        this.cloud = cloud;
        this.key = key;
        this.secret = secret;
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(Duration.ofSeconds(20));
        this.client = RestClient.builder().requestFactory(factory).build();
    }

    public ImageView upload(Principal principal, long restaurantId, MultipartFile file, String imageType, boolean cover, int order) {
        catalog.managedImages(principal, restaurantId);
        CatalogRules.option(imageType, Set.of("COVER", "SPACE", "MENU", "FOOD"));
        require(order >= 0, "Image sort order must be zero or greater.");
        require(!file.isEmpty() && file.getSize() <= 5 * 1024 * 1024, "Choose an image up to 5 MB.");
        String contentType = file.getContentType();
        require(contentType != null && Set.of("image/jpeg", "image/png", "image/webp").contains(contentType),
            "Only JPEG, PNG and WebP images are supported.");
        if (!cloud.matches("[A-Za-z0-9_-]+") || key.isBlank() || secret.isBlank()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Cloudinary is not configured on the server.");
        }

        var parameters = new TreeMap<String, String>();
        parameters.put("allowed_formats", "jpg,jpeg,png,webp");
        parameters.put("format", "webp");
        parameters.put("timestamp", Long.toString(Instant.now().getEpochSecond()));
        var parts = new LinkedMultiValueMap<String, Object>();
        parameters.forEach(parts::add);
        parts.add("file", file.getResource());
        parts.add("api_key", key);
        parts.add("signature", sign(parameters));

        JsonNode result;
        try {
            result = client.post().uri("https://api.cloudinary.com/v1_1/{cloud}/image/upload", cloud)
                .contentType(MediaType.MULTIPART_FORM_DATA).body(parts).retrieve().body(JsonNode.class);
        } catch (RestClientException ex) {
            throw uploadFailed();
        }
        if (result == null || !result.path("secure_url").isString() || !result.path("public_id").isString()) {
            throw uploadFailed();
        }
        return catalog.saveImage(principal, restaurantId, null,
            new ImageInput(result.path("secure_url").asString(), result.path("public_id").asString(), imageType, cover, order));
    }

    private String sign(TreeMap<String, String> parameters) {
        var serialized = new java.util.StringJoiner("&");
        parameters.forEach((name, value) -> serialized.add(name + "=" + value));
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest((serialized + secret).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private ResponseStatusException uploadFailed() {
        return new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Could not upload the image to Cloudinary.");
    }
}
