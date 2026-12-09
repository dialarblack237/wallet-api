package com.example.wallet.service;

import com.example.wallet.domain.Role;
import com.example.wallet.domain.User;
import com.example.wallet.dto.UserDtos.UserResponse;
import com.example.wallet.exception.BusinessRuleException;
import com.example.wallet.exception.ResourceNotFoundException;
import com.example.wallet.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** User administration. UserController referenced this class but it was missing from the source tree. */
@Service
public class UserService {

    private final UserRepository users;

    public UserService(UserRepository users) {
        this.users = users;
    }

    /** ADMIN changes a user's role. An admin cannot remove their own ADMIN role (no lock-out). */
    @Transactional
    public UserResponse changeRole(Long id, Role role, User caller) {
        User target = users.findById(id).orElseThrow(() -> new ResourceNotFoundException("User not found"));
        if (target.getId().equals(caller.getId()) && role != Role.ADMIN) {
            throw new BusinessRuleException("you cannot remove your own ADMIN role");
        }
        target.setRole(role);
        return UserResponse.of(users.save(target));
    }
}
