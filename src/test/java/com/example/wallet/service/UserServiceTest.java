package com.example.wallet.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.example.wallet.domain.Role;
import com.example.wallet.domain.User;
import com.example.wallet.exception.BusinessRuleException;
import com.example.wallet.exception.ResourceNotFoundException;
import com.example.wallet.repository.UserRepository;
import com.example.wallet.support.TestData;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class UserServiceTest {

    @Mock UserRepository users;
    private UserService service;
    private User admin;
    private User alice;

    @BeforeEach
    void setUp() {
        service = new UserService(users);
        admin = TestData.user(1, "admin@x.com", Role.ADMIN);
        alice = TestData.user(2, "alice@x.com", Role.USER);
        when(users.findById(1L)).thenReturn(Optional.of(admin));
        when(users.findById(2L)).thenReturn(Optional.of(alice));
        when(users.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    void adminPromotesUser() {
        assertThat(service.changeRole(2L, Role.ADMIN, admin).role()).isEqualTo(Role.ADMIN);
        assertThat(alice.getRole()).isEqualTo(Role.ADMIN);
    }

    @Test
    void adminDemotesAnotherAdmin() {
        alice.setRole(Role.ADMIN);
        assertThat(service.changeRole(2L, Role.USER, admin).role()).isEqualTo(Role.USER);
    }

    @Test
    void adminCannotDemoteSelf() {
        assertThatThrownBy(() -> service.changeRole(1L, Role.USER, admin)).isInstanceOf(BusinessRuleException.class);
        assertThat(admin.getRole()).isEqualTo(Role.ADMIN);
    }

    @Test
    void unknownUserIs404() {
        when(users.findById(9L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.changeRole(9L, Role.ADMIN, admin)).isInstanceOf(ResourceNotFoundException.class);
    }
}
