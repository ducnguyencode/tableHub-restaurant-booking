package com.services.storage;

import com.cloudinary.Cloudinary;
import com.cloudinary.Transformation;
import com.cloudinary.utils.ObjectUtils;
import com.common.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.Map;
import java.util.Set;

@Service
public class CloudinaryService {

    private static final Logger log = LoggerFactory.getLogger(CloudinaryService.class);
    private static final long MAX_BYTES = 5L * 1024 * 1024;
    private static final Set<String> ALLOWED_TYPES = Set.of("image/jpeg", "image/png", "image/webp");

    private final Cloudinary cloudinary;

    public CloudinaryService(@Value("${app.cloudinary.cloud-name:}") String cloudName,
                             @Value("${app.cloudinary.api-key:}") String apiKey,
                             @Value("${app.cloudinary.api-secret:}") String apiSecret) {
        if (cloudName.isBlank() || apiKey.isBlank() || apiSecret.isBlank()) {
            log.warn("Cloudinary is not configured; image uploads are disabled");
            this.cloudinary = null;
        } else {
            this.cloudinary = new Cloudinary(ObjectUtils.asMap(
                "cloud_name", cloudName, "api_key", apiKey, "api_secret", apiSecret, "secure", true));
        }
    }

    public record UploadedImage(String publicId, String url) {
    }

    public UploadedImage upload(MultipartFile file, String folder) {
        requireConfigured();
        if (file == null || file.isEmpty()) {
            throw ApiException.badRequest("IMAGE_REQUIRED", "Image file is required");
        }
        if (file.getSize() > MAX_BYTES) {
            throw ApiException.badRequest("IMAGE_TOO_LARGE", "Image must be 5 MB or smaller");
        }
        if (file.getContentType() == null || !ALLOWED_TYPES.contains(file.getContentType())) {
            throw ApiException.badRequest("IMAGE_TYPE_NOT_ALLOWED", "Only JPEG, PNG and WebP images are accepted");
        }
        try {
            Map<?, ?> result = cloudinary.uploader().upload(file.getBytes(),
                ObjectUtils.asMap("folder", folder, "resource_type", "image"));
            return new UploadedImage((String) result.get("public_id"), (String) result.get("secure_url"));
        } catch (IOException e) {
            log.error("Cloudinary upload failed: {}", e.getMessage());
            throw ApiException.unavailable("IMAGE_UPLOAD_FAILED", "Image upload failed, please try again later");
        }
    }

    public void delete(String publicId) {
        requireConfigured();
        try {
            cloudinary.uploader().destroy(publicId, ObjectUtils.emptyMap());
        } catch (IOException e) {
            log.error("Cloudinary delete failed for {}: {}", publicId, e.getMessage());
        }
    }

    public String optimizedUrl(String publicId) {
        requireConfigured();
        return cloudinary.url().secure(true)
            .transformation(new Transformation().quality("auto").fetchFormat("auto"))
            .generate(publicId);
    }

    private void requireConfigured() {
        if (cloudinary == null) {
            throw ApiException.unavailable("STORAGE_NOT_CONFIGURED", "Image storage is not configured");
        }
    }
}
