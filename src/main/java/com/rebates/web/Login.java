package com.rebates.web;

import jakarta.servlet.DispatcherType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.server.servlet.CookieSameSiteSupplier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.HexFormat;

/**
 * Requires a login once APP_PASSWORD is set. Without one the app only runs for this computer.
 * The login cookie is signed with a key kept in MySQL, so it still works after a restart or sleep.
 */
@Configuration("login")
public class Login {
    private static final String COOKIE = "remember-me";
    private static final String POLICY = "default-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data:; "
            + "form-action 'self'; base-uri 'none'; frame-ancestors 'none'";

    private final String user;
    private final String password;

    Login(@Value("${rebates.user}") String user, @Value("${rebates.password}") String password,
          @Value("${server.address}") String address) throws UnknownHostException {
        if (password.isEmpty() && !InetAddress.getByName(address).isLoopbackAddress()) {
            throw new IllegalStateException("Set APP_PASSWORD before other computers can reach this app");
        }
        if (!password.isEmpty() && password.length() < 12) {
            throw new IllegalStateException("APP_PASSWORD must have at least 12 characters");
        }
        this.user = user;
        this.password = password;
    }

    /** For the pages: whether to offer Log out. */
    public boolean signedIn() {
        Authentication who = SecurityContextHolder.getContext().getAuthentication();
        return who != null && who.isAuthenticated() && !(who instanceof AnonymousAuthenticationToken);
    }

    /** The API takes the user name and password with each request, and never uses the login cookie. */
    @Bean
    @Order(1)
    SecurityFilterChain apiLogin(HttpSecurity http) {
        http.securityMatcher("/api/**").csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS));
        if (password.isEmpty()) return http.authorizeHttpRequests(a -> a.anyRequest().permitAll()).build();
        return http.authorizeHttpRequests(a -> a.anyRequest().authenticated())
                .httpBasic(b -> b.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED))).build();
    }

    /** SameSiteFilter stops other sites from sending forms, so there is no token that could expire. */
    @Bean
    @Order(2)
    SecurityFilterChain pageLogin(HttpSecurity http, UserDetailsService users, LoginKey key) {
        http.csrf(AbstractHttpConfigurer::disable).headers(h -> h.contentSecurityPolicy(p -> p.policyDirectives(POLICY)));
        if (password.isEmpty()) return http.authorizeHttpRequests(a -> a.anyRequest().permitAll()).build();
        return http.authorizeHttpRequests(a -> a.dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers("/style.css", "/app.js").permitAll().anyRequest().authenticated())
                .formLogin(f -> f.loginPage("/login").usernameParameter("user").permitAll())
                .rememberMe(r -> r.key(key.secret()).rememberMeCookieName(COOKIE).alwaysRemember(true)
                        .tokenValiditySeconds((int) Duration.ofDays(7).toSeconds()).userDetailsService(users))
                .logout(l -> l.logoutRequestMatcher(PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/logout"))
                        .logoutSuccessUrl("/login"))
                .build();
    }

    @Bean
    UserDetailsService users(PasswordEncoder encoder) {
        return password.isEmpty() ? new InMemoryUserDetailsManager()
                : new InMemoryUserDetailsManager(User.withUsername(user).password(encoder.encode(password)).build());
    }

    @Bean
    CookieSameSiteSupplier loginCookieSameSite() {
        return CookieSameSiteSupplier.ofLax().whenHasName(COOKIE);
    }

    @Bean
    LoginKey loginKey(JdbcClient db) {
        byte[] random = new byte[32];
        new SecureRandom().nextBytes(random);
        // Keeps the key that is already there, if any.
        db.sql("INSERT IGNORE INTO login_key (id, secret) VALUES (1, ?)").param(HexFormat.of().formatHex(random)).update();
        return new LoginKey(db.sql("SELECT secret FROM login_key WHERE id = 1").query(String.class).single());
    }

    /**
     * Gives the same result after every restart, which the login cookie depends on. Changing the
     * password changes the result, so it also ends every login.
     */
    record LoginKey(String secret) implements PasswordEncoder {
        @Override
        public String encode(CharSequence password) {
            try {
                Mac mac = Mac.getInstance("HmacSHA256");
                mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
                return HexFormat.of().formatHex(mac.doFinal(password.toString().getBytes(StandardCharsets.UTF_8)));
            } catch (GeneralSecurityException e) {
                throw new IllegalStateException(e);
            }
        }

        @Override
        public boolean matches(CharSequence password, String encoded) {
            return encoded != null && MessageDigest.isEqual(encode(password).getBytes(StandardCharsets.UTF_8),
                    encoded.getBytes(StandardCharsets.UTF_8));
        }

        /** Never show the key in a log. */
        @Override
        public String toString() {
            return "LoginKey";
        }
    }
}
