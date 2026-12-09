package com.example.wallet.controller;

import com.example.wallet.domain.User;
import com.example.wallet.dto.UserDtos.RoleRequest;
import com.example.wallet.dto.UserDtos.UserResponse;
import com.example.wallet.service.UserService;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/users")
public class UserController {

    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    @GetMapping("/me")
    public UserResponse me(@AuthenticationPrincipal User caller) {
        return UserResponse.of(caller);
    }

    /** ADMIN only (enforced in SecurityConfig). */
    @PatchMapping("/{id}/role")
    public UserResponse changeRole(@PathVariable("id") Long id,
                                   @Valid @RequestBody RoleRequest req,
                                   @AuthenticationPrincipal User caller) {
        return userService.changeRole(id, req.role(), caller);
    }
}
