package com.kasumio.auth;

import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    private final JwtAuthenticationFilter jwtAuthenticationFilter;
    private final RateLimitFilter rateLimitFilter;
    private final AdminFirewallFilter adminFirewallFilter;
    private final org.springframework.core.env.Environment environment;

    public SecurityConfig(JwtAuthenticationFilter jwtAuthenticationFilter,
                          RateLimitFilter rateLimitFilter,
                          AdminFirewallFilter adminFirewallFilter,
                          org.springframework.core.env.Environment environment) {
        this.jwtAuthenticationFilter = jwtAuthenticationFilter;
        this.rateLimitFilter = rateLimitFilter;
        this.adminFirewallFilter = adminFirewallFilter;
        this.environment = environment;
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        var argon2 = org.springframework.security.crypto.argon2.Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8();
        var bcrypt = new BCryptPasswordEncoder();
        return new PasswordEncoder() {
            @Override
            public String encode(CharSequence rawPassword) {
                return argon2.encode(rawPassword);
            }

            @Override
            public boolean matches(CharSequence rawPassword, String encodedPassword) {
                if (encodedPassword == null) return false;
                if (encodedPassword.startsWith("$argon2")) {
                    return argon2.matches(rawPassword, encodedPassword);
                }
                return bcrypt.matches(rawPassword, encodedPassword);
            }
        };
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration configuration) throws Exception {
        return configuration.getAuthenticationManager();
    }

    @Bean
    public FilterRegistrationBean<JwtAuthenticationFilter> jwtFilterRegistration(JwtAuthenticationFilter filter) {
        FilterRegistrationBean<JwtAuthenticationFilter> reg = new FilterRegistrationBean<>(filter);
        reg.setEnabled(false);
        return reg;
    }

    @Bean
    public FilterRegistrationBean<RateLimitFilter> rateLimitFilterRegistration(RateLimitFilter filter) {
        FilterRegistrationBean<RateLimitFilter> reg = new FilterRegistrationBean<>(filter);
        reg.setEnabled(false);
        return reg;
    }

    @Bean
    public FilterRegistrationBean<AdminFirewallFilter> adminFirewallFilterRegistration(AdminFirewallFilter filter) {
        FilterRegistrationBean<AdminFirewallFilter> reg = new FilterRegistrationBean<>(filter);
        reg.setEnabled(false);
        return reg;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        boolean isDevOrLocal = Arrays.stream(environment.getActiveProfiles())
                .anyMatch(p -> "local".equalsIgnoreCase(p) || "dev".equalsIgnoreCase(p) || "test".equalsIgnoreCase(p));

        var csrfRepo = org.springframework.security.web.csrf.CookieCsrfTokenRepository.withHttpOnlyFalse();
        csrfRepo.setCookieCustomizer(c -> c.sameSite("Strict").path("/"));
        var csrfHandler = new org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler();
        csrfHandler.setCsrfRequestAttributeName(null);

        http
            .cors(Customizer.withDefaults())
            .csrf(csrf -> csrf
                .csrfTokenRepository(csrfRepo)
                .csrfTokenRequestHandler(csrfHandler)
                .ignoringRequestMatchers(request -> {
                    String uri = request.getRequestURI();
                    return !uri.startsWith("/api/admin") || "/api/admin/auth/login".equals(uri);
                })
            )
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .headers(headers -> headers
                .contentTypeOptions(Customizer.withDefaults())
                .frameOptions(frame -> frame.deny())
                .referrerPolicy(ref -> ref.policy(org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN))
                .httpStrictTransportSecurity(hsts -> hsts.includeSubDomains(true).maxAgeInSeconds(31536000))
                .contentSecurityPolicy(csp -> csp.policyDirectives("default-src 'self'; img-src 'self' data: https:; style-src 'self' 'unsafe-inline'; script-src 'self'; frame-ancestors 'none'"))
            )
            .exceptionHandling(exceptions -> exceptions
                .authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED))
            )
            .authorizeHttpRequests(auth -> {
                // Allow all preflight OPTIONS requests from CORS
                auth.requestMatchers(HttpMethod.OPTIONS, "/**").permitAll();
                // Static public avatars only (case-attachments require authentication)
                auth.requestMatchers("/uploads/avatars/**").permitAll();
                // Public auth endpoints
                auth.requestMatchers("/api/auth/**").permitAll();
                // Multi-step admin auth endpoints (enforced by JwtAuthenticationFilter + AdminAuthController)
                auth.requestMatchers("/api/admin/auth/login", "/api/admin/auth/csrf", "/api/admin/auth/status",
                        "/api/admin/auth/webauthn/**", "/api/admin/auth/face/**", "/api/admin/auth/recovery",
                        "/api/admin/auth/logout").permitAll();
                // Public health check
                auth.requestMatchers(HttpMethod.GET, "/", "/api", "/api/health").permitAll();
                if (isDevOrLocal) {
                    auth.requestMatchers("/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll();
                } else {
                    auth.requestMatchers("/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").denyAll();
                }
                // Public read-only taxonomy endpoints
                auth.requestMatchers(HttpMethod.GET, "/api/skills/**").permitAll();
                auth.requestMatchers(HttpMethod.GET, "/api/discovery/technologies/**").permitAll();
                auth.requestMatchers(HttpMethod.GET, "/api/evidence-templates/**").permitAll();
                auth.requestMatchers(HttpMethod.GET, "/api/organizations/**").permitAll();
                // Admin-only management
                auth.requestMatchers("/api/admin/**").hasRole("ADMIN");
                auth.requestMatchers("/actuator/**").hasRole("ADMIN");
                auth.requestMatchers(HttpMethod.POST, "/api/skills").hasRole("ADMIN");
                auth.requestMatchers(HttpMethod.POST, "/api/organizations").hasRole("ADMIN");
                auth.requestMatchers(HttpMethod.POST, "/api/organizations/*/approve").hasRole("ADMIN");
                auth.requestMatchers(HttpMethod.GET, "/api/organizations/pending").hasRole("ADMIN");
                // Verifier-only endpoints (independent human verification)
                auth.requestMatchers("/api/verifier/**").hasRole("VERIFIER");
                // Verification endpoints (Recruiter or Admin)
                auth.requestMatchers(HttpMethod.POST, "/api/evidence/*/verify").hasAnyRole("RECRUITER", "ADMIN");
                auth.requestMatchers(HttpMethod.GET, "/api/evidence/pending-verification").hasAnyRole("RECRUITER", "ADMIN");
                // All other API requests require authentication (including leaderboard & candidate discovery)
                auth.requestMatchers("/api/**").authenticated();
                auth.anyRequest().denyAll();
            })
            .addFilterBefore(adminFirewallFilter, UsernamePasswordAuthenticationFilter.class)
            .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
            .addFilterBefore(rateLimitFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();
        boolean isProd = Arrays.stream(environment.getActiveProfiles())
                .anyMatch(p -> "prod".equalsIgnoreCase(p));

        List<String> allowedOrigins = new ArrayList<>();
        if (!isProd) {
            allowedOrigins.addAll(Arrays.asList(
                "http://localhost:3000",
                "http://localhost:5173",
                "http://127.0.0.1:3000",
                "http://127.0.0.1:5173"
            ));
        }

        String frontendUrl = System.getenv("FRONTEND_URL");
        if (frontendUrl == null || frontendUrl.isBlank()) {
            frontendUrl = environment.getProperty("kasumio.cors.allowed-origins", "");
        }
        if (frontendUrl != null && !frontendUrl.isBlank()) {
            for (String origin : frontendUrl.split(",")) {
                String trimmed = origin.trim().replaceAll("/+$", "");
                if (!trimmed.isEmpty() && !"*".equals(trimmed) && !allowedOrigins.contains(trimmed)) {
                    allowedOrigins.add(trimmed);
                }
            }
        } else if (isProd) {
            throw new IllegalStateException("FRONTEND_URL (or kasumio.cors.allowed-origins) must be explicitly configured in prod profile.");
        }

        configuration.setAllowedOrigins(allowedOrigins);
        configuration.setAllowedMethods(Arrays.asList("GET", "POST", "PUT", "DELETE", "OPTIONS", "PATCH", "HEAD"));
        configuration.setAllowedHeaders(Arrays.asList("Authorization", "Content-Type", "Accept", "X-Requested-With", "Origin", "Access-Control-Request-Method", "Access-Control-Request-Headers", "X-XSRF-TOKEN"));
        configuration.setExposedHeaders(Arrays.asList("Authorization", "Content-Disposition"));
        configuration.setAllowCredentials(true);
        configuration.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }
}
