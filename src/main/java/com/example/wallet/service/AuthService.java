package com.example.wallet.service;

import com.example.wallet.domain.Role;
import com.example.wallet.domain.User;
import com.example.wallet.dto.UserDtos.LoginRequest;
import com.example.wallet.dto.UserDtos.RegisterRequest;
import com.example.wallet.exception.EmailAlreadyUsedException;
import com.example.wallet.exception.InvalidCredentialsException;
import com.example.wallet.repository.UserRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;

@Service
public class AuthService {

    private final UserRepository users;
    private final PasswordEncoder encoder;

    public AuthService(UserRepository users, PasswordEncoder encoder) {
        this.users = users;
        this.encoder = encoder;
    }

    /** Public registration always creates a USER; ADMIN comes only from the bootstrap variables. */
    @Transactional
    public User register(RegisterRequest req) {
        String email = req.email().trim().toLowerCase(Locale.ROOT);
        if (users.existsByEmailIgnoreCase(email)) {
            throw new EmailAlreadyUsedException("email already registered");
        }
        User u = new User(email, encoder.encode(req.password()), req.displayName().trim());
        u.setRole(Role.USER);
        return users.save(u);
    }

    @Transactional(readOnly = true)
    public User login(LoginRequest req) {
        User u = users.findByEmailIgnoreCase(req.email().trim().toLowerCase(Locale.ROOT))
                .orElseThrow(InvalidCredentialsException::new);
        if (!encoder.matches(req.password(), u.getPassword())) {
            throw new InvalidCredentialsException();
        }
        return u;
    }
}
