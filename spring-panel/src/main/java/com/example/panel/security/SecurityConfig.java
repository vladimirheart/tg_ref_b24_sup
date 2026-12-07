package com.example.panel.security;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.security.autoconfigure.web.servlet.PathRequest;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.context.DelegatingSecurityContextRepository;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.RequestAttributeSecurityContextRepository;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.DispatcherTypeRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

@Configuration
@EnableMethodSecurity
@EnableConfigurationProperties({PanelSecurityProperties.class, AccessRecoveryProperties.class})
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http,
                                                   SecurityHeadersFilter securityHeadersFilter,
                                                   ObjectProvider<UserLastActivityFilter> userLastActivityFilter,
                                                   DaoAuthenticationProvider daoAuthenticationProvider,
                                                   UserDetailsService userDetailsService,
                                                   UserRepositoryUserDetailsService users,
                                                   PanelSecurityProperties securityProperties,
                                                   PublicAuthenticationGuard publicGuard,
                                                   RequestClientAddressResolver clientAddresses) throws Exception {
        var publicRequests = new OrRequestMatcher(
                new DispatcherTypeRequestMatcher(DispatcherType.ERROR),
                PathRequest.toStaticResources().atCommonLocations(),
                new OrRequestMatcher(java.util.stream.Stream.of(
                        "/css/**", "/js/**", "/images/**", "/vendor/**", "/webjars/**",
                        "/favicon.ico", "/*.svg", "/*.png", "/login",
                        "/api/password-reset-requests/public",
                        "/actuator/health", "/actuator/health/**", "/actuator/info", "/actuator/prometheus",
                        "/internal/api/bot/**", "/internal/observability/alertmanager", "/webhooks/max/**",
                        "/error", "/error/**"
                ).flatMap(pattern -> pattern.endsWith("**") ? java.util.stream.Stream.of(pattern)
                        : java.util.stream.Stream.of(pattern, pattern + "/"))
                    .<RequestMatcher>map(pattern -> PathPatternRequestMatcher.withDefaults().matcher(pattern)).toList()));
        var contexts = new DelegatingSecurityContextRepository(
                new RequestAttributeSecurityContextRepository(), new HttpSessionSecurityContextRepository());
        http
                // SecurityHeadersFilter supplies DENY by default. Typed document previews override it with SAMEORIGIN.
                .headers(headers -> headers.frameOptions(frame -> frame.disable()))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(publicRequests).permitAll()
                        .anyRequest().authenticated()
                )
                .securityContext(context -> context.securityContextRepository(contexts))
                .with(new ExactFormLoginConfigurer(), form -> form
                        .loginPage("/login")
                        .defaultSuccessUrl("/post-login", true)
                        .failureHandler((request, response, failure) -> {
                            publicGuard.recordFailure("login_failed", clientAddresses.resolve(request), request.getParameter("username"), request.getHeader("User-Agent"));
                            Object started = request.getAttribute(LoginRequestGuardFilter.START);
                            publicGuard.finish(started instanceof Long value ? value : System.nanoTime());
                            response.setHeader("Cache-Control", "no-store");
                            response.sendRedirect(request.getContextPath() + "/login?error");
                        })
                        .permitAll()
                )
                .rememberMe(rememberMe -> rememberMe
                        .key(securityProperties.getRememberMeKey())
                        .rememberMeServices(new VersionedRememberMeServices(securityProperties.getRememberMeKey(), users))
                )
                .logout(logout -> logout
                        .logoutUrl("/logout")
                        .logoutRequestMatcher(PathPatternRequestMatcher.withDefaults().matcher("/logout"))
                        .deleteCookies("JSESSIONID")
                        .logoutSuccessUrl("/login?logout")
                        .permitAll()
                )
                .csrf(csrf -> csrf
                        .csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse())
                        .ignoringRequestMatchers("/webhooks/max/**", "/internal/api/bot/**", "/internal/observability/alertmanager")
                )
                .sessionManagement(session -> session
                        .sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED)
                        .maximumSessions(5)
                        .maxSessionsPreventsLogin(false)
                )
                .exceptionHandling(ex -> ex
                        // JSON clients must never receive the HTML login page after session loss.
                        .authenticationEntryPoint((request, response, authenticationException) -> {
                            String accept = request.getHeader("Accept");
                            boolean jsonApi = request.getRequestURI().startsWith("/api/")
                                    && accept != null
                                    && accept.toLowerCase(java.util.Locale.ROOT).contains("application/json");
                            if (jsonApi) {
                                response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                                response.setContentType("application/json;charset=UTF-8");
                                response.setHeader("Cache-Control", "no-store");
                                response.getWriter().write("{\"success\":false,\"error\":\"Authentication required\",\"code\":\"AUTHENTICATION_REQUIRED\"}");
                                return;
                            }
                            new LoginUrlAuthenticationEntryPoint("/login")
                                    .commence(request, response, authenticationException);
                        })
                        .accessDeniedHandler((request, response, accessDeniedException) -> {
                    String uri = request.getRequestURI();

                    if (uri.startsWith("/api/")) {
                        response.setStatus(403);
                        response.setContentType("application/json;charset=UTF-8");
                        response.getWriter().write("{\"success\":false,\"error\":\"Forbidden (CSRF or access denied)\"}");
                        return;
                    }

                    response.sendRedirect("/error/403");
                }))
                .addFilterAfter(securityHeadersFilter, org.springframework.security.web.csrf.CsrfFilter.class);

        http.addFilterBefore(new SessionAuthorityFilter(users, publicRequests, contexts, securityProperties.getRememberMeKey()),
                org.springframework.security.web.authentication.AnonymousAuthenticationFilter.class);
        http.addFilterAfter(new SettingsWritePermissionFilter(),
                org.springframework.security.web.authentication.AnonymousAuthenticationFilter.class);
        UserLastActivityFilter activityFilter = userLastActivityFilter.getIfAvailable();
        if (activityFilter != null) {
            http.addFilterAfter(activityFilter, org.springframework.security.web.authentication.AnonymousAuthenticationFilter.class);
        }

        http.authenticationProvider(daoAuthenticationProvider);
        http.addFilterBefore(new LoginRequestGuardFilter(publicGuard, clientAddresses),
                org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new LegacyCompatiblePasswordEncoder();
    }

    @Bean
    @org.springframework.context.annotation.Primary
    public UserRepositoryUserDetailsService userRepositoryUserDetailsService(
            @org.springframework.beans.factory.annotation.Qualifier("usersJdbcTemplate") ObjectProvider<JdbcTemplate> jdbcTemplate,
            PasswordEncoder passwordEncoder
    ) {
        JdbcTemplate template = jdbcTemplate.getIfAvailable();
        if (template == null) {
            return new UserRepositoryUserDetailsService(new JdbcTemplate(), passwordEncoder);
        }
        return new UserRepositoryUserDetailsService(template, passwordEncoder);
    }

    @Bean
    public UserDetailsService userDetailsService(UserRepositoryUserDetailsService delegate) {
        if (delegate.getJdbcTemplate() == null || delegate.getDataSource() == null) {
            return new InMemoryUserDetailsManager();
        }
        return delegate;
    }

    @Bean
    public DaoAuthenticationProvider daoAuthenticationProvider(UserDetailsService userDetailsService, PasswordEncoder passwordEncoder) {
        return new UniformAuthenticationProvider(userDetailsService, passwordEncoder);
    }

    @Bean
    public RequestClientAddressResolver requestClientAddressResolver(AccessRecoveryProperties properties) {
        return new RequestClientAddressResolver(properties);
    }

    @Bean
    public PublicAuthenticationGuard publicAuthenticationGuard(
            @org.springframework.beans.factory.annotation.Qualifier("usersJdbcTemplate") JdbcTemplate jdbc,
            AccessRecoveryProperties properties) {
        return new PublicAuthenticationGuard(jdbc, properties);
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration configuration) throws Exception {
        return configuration.getAuthenticationManager();
    }
}




