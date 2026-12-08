package com.sso.web.ssr;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;

/**
 * Default web security filter chain protecting SSR, mobile, and standard Spring Security WebAuthn registration endpoints.
 */
@Configuration
public class WebSecurityConfig {

    @Bean
    @Order(2)
    public SecurityFilterChain defaultSecurityFilterChain(
            HttpSecurity http,
            @Value("${sso.passkey.rp-id:localhost}") String rpId,
            @Value("${sso.passkey.rp-name:SSO Platform}") String rpName,
            @Value("${sso.passkey.origin:https://localhost:8443}") String originUrl
    ) throws Exception {
        http
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/login", "/login/cancel", "/login/events", "/login/qr", "/error", "/favicon.ico", "/css/**", "/js/**", "/images/**").permitAll()
                        .anyRequest().authenticated()
                )
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint(new LoginUrlAuthenticationEntryPoint("/login"))
                )
                .logout(logout -> logout.logoutSuccessUrl("/login?logout").permitAll())
                .webAuthn(webAuthn -> webAuthn
                        .rpId(rpId)
                        .rpName(rpName)
                        .allowedOrigins(originUrl)
                        .disableDefaultRegistrationPage(true)
                )
                .httpBasic(Customizer.withDefaults());
        return http.build();
    }
}
