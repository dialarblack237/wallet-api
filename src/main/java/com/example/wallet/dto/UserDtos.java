package com.example.wallet.dto;

import com.example.wallet.domain.Role;
import com.example.wallet.domain.User;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public final class UserDtos {

    private UserDtos() {}

    public record RegisterRequest(
            @NotBlank(message = "email is required")
            @Email(message = "email must be a valid address")
            @Size(max = 150, message = "email must be at most 150 characters")
            String email,

            @NotBlank(message = "password is required")
            @Size(min = 8, max = 72, message = "password must be 8-72 characters")
            String password,

            @NotBlank(message = "displayName is required")
            @Size(max = 60, message = "displayName must be at most 60 characters")
            String displayName
    ) {}

    public record LoginRequest(
            @NotBlank(message = "email is required") String email,
            @NotBlank(message = "password is required") String password
    ) {}

    public record RoleRequest(
            @NotNull(message = "role is required") Role role
    ) {}

    public record UserResponse(Long id, String email, String displayName, Role role) {
        public static UserResponse of(User u) {
            return new UserResponse(u.getId(), u.getEmail(), u.getDisplayName(), u.getRole());
        }
    }

    public record AuthResponse(String accessToken, String tokenType, long expiresIn, UserResponse user) {}
}
