package ua.edu.ldubgd.printforge.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
import java.util.List;
import java.util.Locale;

@Component
class AccountSetup implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(AccountSetup.class);
    private static final List<String> DEMO_EMAILS =
            List.of("operator@printforge.test", "client@printforge.test", "client2@printforge.test");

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
        String password = env.getProperty("PRINTFORGE_DEMO_PASSWORD", "");
        if (password.isEmpty()) {
            for (String email : DEMO_EMAILS) {
                accounts.findByEmailIgnoreCase(email).ifPresent(account -> account.setPasswordHash("{disabled}"));
            }
            log.info("Demo accounts disabled. Set PRINTFORGE_DEMO_PASSWORD to enable them.");
            return;
        }
        requirePassword(password);
        for (String email : DEMO_EMAILS) {
            Account account = accounts.findByEmailIgnoreCase(email).orElseThrow();
            changeIfNeeded(account, password);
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
