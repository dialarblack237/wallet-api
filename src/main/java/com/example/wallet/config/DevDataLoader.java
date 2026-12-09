package com.example.wallet.config;

import com.example.wallet.domain.Account;
import com.example.wallet.domain.Role;
import com.example.wallet.domain.User;
import com.example.wallet.dto.TransactionDtos.DepositRequest;
import com.example.wallet.dto.TransactionDtos.TransferRequest;
import com.example.wallet.repository.AccountRepository;
import com.example.wallet.repository.UserRepository;
import com.example.wallet.service.WalletService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * Loads FICTIONAL sample data into an empty dev database (only when app.dev-data.enabled=true):
 * imaginary people with example.com addresses and play money. The balances are created through
 * the real service methods, so the ledger is complete and reconciliation passes from the start.
 * Every account uses the password "dev-password". Never enable this in production.
 */
@Component
@ConditionalOnProperty(name = "app.dev-data.enabled", havingValue = "true")
public class DevDataLoader implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DevDataLoader.class);
    static final String DEV_PASSWORD = "dev-password";

    private final UserRepository users;
    private final AccountRepository accounts;
    private final WalletService wallet;
    private final PasswordEncoder encoder;

    public DevDataLoader(UserRepository users,
                         AccountRepository accounts,
                         WalletService wallet,
                         PasswordEncoder encoder) {
        this.users = users;
        this.accounts = accounts;
        this.wallet = wallet;
        this.encoder = encoder;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (accounts.count() > 0 || users.existsByEmailIgnoreCase("alice@example.com")) {
            return;
        }
        User admin = users.findByEmailIgnoreCase("admin@example.com")
                .orElseGet(() -> user("admin@example.com", "Fictional Admin", Role.ADMIN));
        User alice = user("alice@example.com", "Alice Fictional", Role.USER);
        User bob = user("bob@example.com", "Bob Fictional", Role.USER);

        Account aliceXaf = accounts.save(new Account(alice, "XAF"));
        Account bobXaf = accounts.save(new Account(bob, "XAF"));
        accounts.save(new Account(alice, "EUR"));

        wallet.deposit(admin, "seed-deposit-alice", new DepositRequest(
                aliceXaf.getId(), 250_000, "XAF", "Fictional play-money funding"));
        wallet.deposit(admin, "seed-deposit-bob", new DepositRequest(
                bobXaf.getId(), 100_000, "XAF", "Fictional play-money funding"));
        wallet.transfer(alice, "seed-transfer-1", new TransferRequest(
                aliceXaf.getId(), bobXaf.getId(), 15_000, "XAF", "Fictional lunch share"));

        log.info("Loaded FICTIONAL dev data (play money). Accounts: admin@example.com, alice@example.com, "
                + "bob@example.com (password: {})", DEV_PASSWORD);
    }

    private User user(String email, String name, Role role) {
        User u = new User(email, encoder.encode(DEV_PASSWORD), name);
        u.setRole(role);
        return users.save(u);
    }
}
