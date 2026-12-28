package com.controllers.user;

import com.services.auth.UserProfileService;
import com.services.auth.UserProfileService.Profile;
import java.security.Principal;
import org.springframework.http.CacheControl;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping("/api/v1/me")
public class UserProfileController {
    private final UserProfileService profiles;

    public UserProfileController(UserProfileService profiles) {
        this.profiles = profiles;
    }

    @GetMapping
    public ResponseEntity<Profile> read(Principal principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
            .body(profiles.get(Long.parseLong(principal.getName())));
    }

    @PatchMapping
    public ResponseEntity<Profile> update(Principal principal, @RequestBody JsonNode patch) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
            .body(profiles.update(Long.parseLong(principal.getName()), patch));
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ProblemDetail respondToProfileError(ResponseStatusException error) {
        return error.getBody();
    }
}
