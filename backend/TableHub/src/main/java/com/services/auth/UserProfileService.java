package com.services.auth;

import com.entities.User;
import com.repositories.UserRepository;
import java.util.Date;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;

@Service
public class UserProfileService {
    private static final Set<String> EDITABLE_FIELDS = Set.of("fullName", "phone");
    private final UserRepository users;

    public record Profile(String fullName, String email, String phone) {
        private static Profile of(User user) {
            return new Profile(user.getFullName(), user.getEmail(), user.getPhone());
        }

        @Override
        public String toString() {
            return "Profile[personal details redacted]";
        }
    }

    public UserProfileService(UserRepository users) {
        this.users = users;
    }

    @Transactional(readOnly = true)
    public Profile get(long userId) {
        return Profile.of(requireActive(users.findById(userId).orElse(null)));
    }

    @Transactional
    public Profile update(long userId, JsonNode patch) {
        if (!patch.isObject() || patch.isEmpty()) {
            throw badRequest("Provide a name or phone number to update.");
        }
        if (patch.has("email")) throw badRequest("The sign-in email cannot be changed.");
        if (patch.properties().stream().anyMatch(field -> !EDITABLE_FIELDS.contains(field.getKey()))) {
            throw badRequest("Only your name and phone number can be updated.");
        }

        User user = requireActive(users.findForUpdate(userId).orElse(null));
        if (patch.has("fullName")) {
            var name = patch.get("fullName");
            if (!name.isString() || name.asString().isBlank() || name.asString().strip().length() > 150) {
                throw badRequest("Enter a name of up to 150 characters.");
            }
            user.setFullName(name.asString().strip());
        }
        if (patch.has("phone")) {
            var phone = patch.get("phone");
            if (!phone.isNull() && (!phone.isString() || phone.asString().strip().length() > 20)) {
                throw badRequest("Enter a phone number of up to 20 characters.");
            }
            user.setPhone(phone.isNull() || phone.asString().isBlank() ? null : phone.asString().strip());
        }
        user.setUpdatedAt(new Date());
        return Profile.of(user);
    }

    private static User requireActive(User user) {
        if (user == null || !"ACTIVE".equals(user.getStatus())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Please sign in.");
        }
        return user;
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
