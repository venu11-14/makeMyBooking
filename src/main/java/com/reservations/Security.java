package com.reservations;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.http.HttpStatus;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;

@Configuration
class Security {
    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    UserDetailsService users(JdbcTemplate db) {
        return email -> db.query(
            "SELECT email, password_hash, role FROM accounts WHERE email = ?",
            (row, index) -> User.withUsername(row.getString("email"))
                .password(row.getString("password_hash")).roles(row.getString("role")).build(),
            email.trim()).stream().findFirst()
            .orElseThrow(() -> new UsernameNotFoundException("Account not found"));
    }

    @Bean
    SecurityFilterChain reservationSecurityFilterChain(HttpSecurity http) throws Exception {
        return http.authorizeHttpRequests(access -> access
            .requestMatchers("/api/business/**").hasRole("BUSINESS")
            .requestMatchers("/api/bookings", "/api/bookings/**").hasRole("GUEST")
            .requestMatchers("/", "/index.html", "/api/hotels", "/api/hotels/**").authenticated()
            .anyRequest().permitAll())
            .formLogin(login -> login.loginPage("/sign-in.html").loginProcessingUrl("/login")
                .successHandler((request, response, authentication) -> {
                    String selectedRole = request.getParameter("role");
                    boolean matches = authentication.getAuthorities().stream()
                        .anyMatch(authority -> authority.getAuthority().equals("ROLE_" + selectedRole));
                    if (matches) {
                        response.sendRedirect("/");
                    } else {
                        new SecurityContextLogoutHandler().logout(request, response, authentication);
                        response.sendRedirect("/sign-in.html?accountTypeError");
                    }
                })
                .failureUrl("/sign-in.html?loginError"))
            .logout(logout -> logout.logoutSuccessUrl("/sign-in.html"))
            .exceptionHandling(errors -> errors.defaultAuthenticationEntryPointFor(
                new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED),
                PathPatternRequestMatcher.withDefaults().matcher("/api/**")))
            .build();
    }
}
