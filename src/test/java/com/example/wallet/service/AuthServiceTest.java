package com.example.wallet.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.wallet.domain.Role;
import com.example.wallet.domain.User;
import com.example.wallet.dto.UserDtos.LoginRequest;
import com.example.wallet.dto.UserDtos.RegisterRequest;
import com.example.wallet.exception.EmailAlreadyUsedException;
import com.example.wallet.exception.InvalidCredentialsException;
import com.example.wallet.repository.UserRepository;
import com.example.wallet.support.TestData;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AuthServiceTest {

    @Mock UserRepository users;
    @Mock PasswordEncoder encoder;

    private AuthService service;

    @BeforeEach
    void setUp() {
        service = new AuthService(users, encoder);
        when(encoder.encode("secret123")).thenReturn("ENCODED");
        when(users.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    void registerNormalizesEmailAndHashesPassword() {
        User u = service.register(new RegisterRequest("  Alice@Example.COM ", "secret123", "  Alice  "));
        assertThat(u.getEmail()).isEqualTo("alice@example.com");
        assertThat(u.getPassword()).isEqualTo("ENCODED").isNotEqualTo("secret123");
        assertThat(u.getDisplayName()).isEqualTo("Alice");
    }

    @Test
    void registerAlwaysCreatesPlainUser() {
        assertThat(service.register(new RegisterRequest("a@x.com", "secret123", "A")).getRole()).isEqualTo(Role.USER);
    }

    @Test
    void registerRejectsDuplicateEmail() {
        when(users.existsByEmailIgnoreCase("a@x.com")).thenReturn(true);
        assertThatThrownBy(() -> service.register(new RegisterRequest("A@x.com", "secret123", "A")))
                .isInstanceOf(EmailAlreadyUsedException.class);
        verify(users, never()).save(any());
    }

    @Test
    void registerSavesTheUserOnce() {
        service.register(new RegisterRequest("a@x.com", "secret123", "A"));
        ArgumentCaptor<User> cap = ArgumentCaptor.forClass(User.class);
        verify(users).save(cap.capture());
        assertThat(cap.getValue().getEmail()).isEqualTo("a@x.com");
    }

    @Test
    void loginReturnsUserOnCorrectPassword() {
        User stored = TestData.user(5, "a@x.com", Role.USER);
        when(users.findByEmailIgnoreCase("a@x.com")).thenReturn(Optional.of(stored));
        when(encoder.matches("secret123", "hash")).thenReturn(true);
        assertThat(service.login(new LoginRequest(" A@X.com ", "secret123"))).isSameAs(stored);
    }

    @Test
    void loginWithWrongPasswordFails() {
        User stored = TestData.user(5, "a@x.com", Role.USER);
        when(users.findByEmailIgnoreCase("a@x.com")).thenReturn(Optional.of(stored));
        when(encoder.matches("nope", "hash")).thenReturn(false);
        assertThatThrownBy(() -> service.login(new LoginRequest("a@x.com", "nope")))
                .isInstanceOf(InvalidCredentialsException.class);
    }

    @Test
    void loginWithUnknownEmailGivesSameErrorAsWrongPassword() {
        when(users.findByEmailIgnoreCase("ghost@x.com")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.login(new LoginRequest("ghost@x.com", "secret123")))
                .isInstanceOf(InvalidCredentialsException.class)
                .hasMessage("invalid email or password");
    }
}
