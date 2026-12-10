package ua.edu.ldubgd.printforge.security;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import ua.edu.ldubgd.printforge.workshop.Account;
import ua.edu.ldubgd.printforge.workshop.AccountRepository;
import ua.edu.ldubgd.printforge.workshop.Role;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

@Component
class AccountSetup implements ApplicationRunner {

    private final Environment env;
    private final AccountRepository accounts;
    private final PasswordEncoder encoder;

    AccountSetup(Environment env, AccountRepository accounts, PasswordEncoder encoder) {
        this.env = env;
        this.accounts = accounts;
        this.encoder = encoder;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments arguments) {
        if (env.acceptsProfiles(Profiles.of("dev"))) {
            enableDemoAccounts();
        }
        if (env.acceptsProfiles(Profiles.of("prod"))) {
            provision("PRINTFORGE_OPERATOR", "Оператор майстерні", Role.OPERATOR);
            provision("PRINTFORGE_CUSTOMER", "Клієнт майстерні", Role.CUSTOMER);
        }
    }

    private void enableDemoAccounts() {
        String sharedPassword = env.getProperty("PRINTFORGE_DEMO_PASSWORD", "");
        for (DemoAccount demo : DemoAccount.values()) {
            String password = env.getProperty(demo.passwordVariable, sharedPassword);
            var account = accounts.findByEmailIgnoreCase(demo.email);
            if (password.isEmpty()) {
                account.ifPresent(existing -> existing.setPasswordHash("{disabled}"));
                continue;
            }
            requirePassword(password);
            changeIfNeeded(account.orElseThrow(), password);
        }
    }

    private void provision(String prefix, String displayName, Role role) {
        String email = env.getProperty(prefix + "_EMAIL", "").strip().toLowerCase(Locale.ROOT);
        String password = env.getProperty(prefix + "_PASSWORD", "");
        if (email.isEmpty() && password.isEmpty()) {
            return;
        }
        if (!email.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+") || email.length() > 254) {
            throw new IllegalStateException(prefix + "_EMAIL must be a valid email address");
        }
        requirePassword(password);
        Account account = accounts.findByEmailIgnoreCase(email).orElse(null);
        if (account == null) {
            accounts.save(new Account(email, displayName, encoder.encode(password), role));
        } else if (account.getRole() == role) {
            changeIfNeeded(account, password);
        } else {
            throw new IllegalStateException("Provisioned email is assigned to a different role");
        }
    }

    private void changeIfNeeded(Account account, String password) {
        if (!account.getPasswordHash().startsWith("$2") || !encoder.matches(password, account.getPasswordHash())) {
            account.setPasswordHash(encoder.encode(password));
        }
    }

    private static void requirePassword(String password) {
        int bytes = password.getBytes(StandardCharsets.UTF_8).length;
        if (bytes < 8 || bytes > 72) {
            throw new IllegalStateException("Configured PrintForge passwords must use 8 to 72 UTF-8 bytes");
        }
    }
}
