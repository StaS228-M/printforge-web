package ua.edu.ldubgd.printforge.security;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import ua.edu.ldubgd.printforge.workshop.Account;
import ua.edu.ldubgd.printforge.workshop.AccountRepository;
import ua.edu.ldubgd.printforge.workshop.Role;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AccountSetupTest {
    @Test
    void accountSecretsOverrideLocalFallbackAndSurviveRestart() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("PRINTFORGE_DEMO_PASSWORD", "shared-test-secret")
                .withProperty(DemoAccount.OPERATOR.passwordVariable, "operator-test-secret")
                .withProperty(DemoAccount.CUSTOMER.passwordVariable, "");
        env.setActiveProfiles("dev");
        AccountRepository accounts = mock(AccountRepository.class);
        Account operator = seed(accounts, DemoAccount.OPERATOR, Role.OPERATOR);
        Account customer = seed(accounts, DemoAccount.CUSTOMER, Role.CUSTOMER);
        Account secondCustomer = seed(accounts, DemoAccount.SECOND_CUSTOMER, Role.CUSTOMER);
        BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);
        AccountSetup setup = new AccountSetup(env, accounts, encoder);

        setup.run(null);

        assertThat(encoder.matches("operator-test-secret", operator.getPasswordHash())).isTrue();
        assertThat(encoder.matches("shared-test-secret", operator.getPasswordHash())).isFalse();
        assertThat(customer.getPasswordHash()).isEqualTo("{disabled}");
        assertThat(encoder.matches("shared-test-secret", secondCustomer.getPasswordHash())).isTrue();
        String hash = operator.getPasswordHash();

        setup.run(null);

        assertThat(operator.getPasswordHash()).isEqualTo(hash);
    }

    private static Account seed(AccountRepository accounts, DemoAccount demo, Role role) {
        Account account = new Account(demo.email, demo.login, "{disabled}", role);
        when(accounts.findByEmailIgnoreCase(demo.email)).thenReturn(Optional.of(account));
        return account;
    }
}
