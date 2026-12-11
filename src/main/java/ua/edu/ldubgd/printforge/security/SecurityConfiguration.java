package ua.edu.ldubgd.printforge.security;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import tools.jackson.databind.ObjectMapper;
import ua.edu.ldubgd.printforge.workshop.AccountRepository;
import ua.edu.ldubgd.printforge.workshop.WorkshopDtos.Actor;

import java.io.IOException;
import java.net.URI;

@Configuration(proxyBeanMethods = false)
@EnableWebSecurity
public class SecurityConfiguration {
    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    UserDetailsService workshopUsers(AccountRepository accounts) {
        return login -> accounts.findByEmailIgnoreCase(DemoAccount.emailForLogin(login))
                .map(account -> User.withUsername(account.getEmail())
                        .password(account.getPasswordHash())
                        .disabled(!account.getPasswordHash().startsWith("$2"))
                        .roles(account.getRole().name()).build())
                .orElseThrow(() -> new UsernameNotFoundException("Account not found"));
    }

    @Bean @Order(1)
    SecurityFilterChain apiSecurity(HttpSecurity http, ObjectMapper mapper) {
        // API uses HTTP Basic only. Browser form submissions cannot reach JSON POST/PUT mappings.
        return http.securityMatcher("/api/**")
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .csrf(AbstractHttpConfigurer::disable)
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.POST, "/api/orders/*/job/*").hasRole("OPERATOR")
                        .requestMatchers(HttpMethod.POST, "/api/materials").hasRole("OPERATOR")
                        .requestMatchers(HttpMethod.PUT, "/api/materials/*").hasRole("OPERATOR")
                        .requestMatchers(HttpMethod.DELETE, "/api/materials/*").hasRole("OPERATOR")
                        .anyRequest().hasAnyRole("CUSTOMER", "OPERATOR"))
                .httpBasic(basic -> basic.authenticationEntryPoint((request, response, denied) -> {
                    response.setHeader("WWW-Authenticate", "Basic realm=\"PrintForge\", charset=\"UTF-8\"");
                    problem(request, response, mapper, HttpStatus.UNAUTHORIZED, "Потрібна автентифікація");
                }))
                .exceptionHandling(errors -> errors.accessDeniedHandler((request, response, denied) ->
                        problem(request, response, mapper, HttpStatus.FORBIDDEN, "Недостатньо прав для цієї дії")))
                .build();
    }

    @Bean @Order(2)
    SecurityFilterChain webSecurity(HttpSecurity http) {
        return http.authorizeHttpRequests(auth -> auth
                        .dispatcherTypeMatchers(DispatcherType.ERROR, DispatcherType.FORWARD).permitAll()
                        .requestMatchers("/login", "/css/**", "/js/**", "/img/**", "/fonts/**", "/favicon.ico", "/error",
                                "/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**", "/actuator/health").permitAll()
                        .requestMatchers("/queue", "/queue/**", "/materials", "/materials/**", "/printers", "/printers/**")
                        .hasRole("OPERATOR")
                        .anyRequest().hasAnyRole("CUSTOMER", "OPERATOR"))
                .formLogin(login -> login.loginPage("/login").defaultSuccessUrl("/", false).permitAll())
                .logout(logout -> logout.logoutSuccessUrl("/login?logout"))
                .csrf(Customizer.withDefaults()).build();
    }

    public static Actor actor(Authentication auth) {
        boolean operator = auth.getAuthorities().stream().anyMatch(role -> role.getAuthority().equals("ROLE_OPERATOR"));
        return new Actor(auth.getName(), operator);
    }

    private static void problem(HttpServletRequest request, HttpServletResponse response,
                                ObjectMapper mapper, HttpStatus status, String detail) throws IOException {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setInstance(URI.create(request.getRequestURI()));
        response.setStatus(status.value());
        response.setContentType("application/problem+json");
        mapper.writeValue(response.getOutputStream(), problem);
    }
}
