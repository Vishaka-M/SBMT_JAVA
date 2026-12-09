package in.sbmt.transport;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.web.util.matcher.AntPathRequestMatcher;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
public class SecurityConfig {

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    UserDetailsService users(
            @Value("${sbmt.owner.username}") String username,
            @Value("${sbmt.owner.password}") String password,
            PasswordEncoder encoder) {

        return new InMemoryUserDetailsManager(
                User.withUsername(username)
                        .password(encoder.encode(password))
                        .roles("OWNER")
                        .build()
        );
    }

    @Bean
    SecurityFilterChain filter(
            HttpSecurity http,
            @Value("${sbmt.remember.key}") String rememberKey
    ) throws Exception {

        return http
                .csrf(csrf -> csrf.ignoringRequestMatchers(new AntPathRequestMatcher("/api/bookings", "POST")))
                .authorizeHttpRequests(a -> a
                        .requestMatchers(
                                "/", "/customer.html",
                                "/favicon.ico", "/error"
                        ).permitAll()
                        .requestMatchers(
                                HttpMethod.POST, "/api/bookings"
                        ).permitAll()
                        .requestMatchers(
                                "/owner.html", "/owner-api.js", "/api/owner/**"
                        ).hasRole("OWNER")
                        .anyRequest().denyAll()
                )
                .formLogin(form -> form
                        .defaultSuccessUrl("/owner.html", true)
                        .permitAll()
                )
                .logout(logout -> logout.logoutSuccessUrl("/login?logout").permitAll())
                .rememberMe(remember -> remember
                        .key(rememberKey)
                        .tokenValiditySeconds(60 * 60 * 24 * 30)
                )
                .build();
    }
}
