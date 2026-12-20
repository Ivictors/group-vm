package com.groupvm.inventory.resource;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.converter.Converter;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtDecoders;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint;
import org.springframework.security.oauth2.server.resource.web.access.BearerTokenAccessDeniedHandler;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;

import java.io.IOException;
import java.util.List;
import java.util.Map;

@Configuration
public class InventorySecurity {
    private static final String ADMIN_ROLE = "inventory_admin";

    @Bean
    JwtDecoder inventoryJwtDecoder(
            @Value("${spring.security.oauth2.resourceserver.jwt.issuer-uri}") String issuer,
            @Value("${spring.security.oauth2.resourceserver.jwt.jwk-set-uri:}") String jwkSetUri) {
        NimbusJwtDecoder decoder = jwkSetUri.isBlank()
                ? (NimbusJwtDecoder) JwtDecoders.fromIssuerLocation(issuer)
                : NimbusJwtDecoder.withJwkSetUri(jwkSetUri).build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(issuer),
                new JwtClaimValidator<List<String>>("aud", audiences ->
                        audiences != null && audiences.contains("inventory-service")),
                new JwtClaimValidator<String>("sub", subject ->
                        subject != null && !subject.isBlank())));
        return decoder;
    }

    @Bean
    SecurityFilterChain inventoryFilterChain(HttpSecurity http, ObjectMapper mapper) throws Exception {
        var bearerEntry = new BearerTokenAuthenticationEntryPoint();
        var bearerDenied = new BearerTokenAccessDeniedHandler();
        org.springframework.security.web.AuthenticationEntryPoint unauthorized = (request, response, failure) -> {
            bearerEntry.commence(request, response, failure);
            writeProblem(request, response, mapper, HttpStatus.UNAUTHORIZED);
        };
        return http
                .csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(unauthorized)
                        .accessDeniedHandler((request, response, failure) -> {
                            bearerDenied.handle(request, response, failure);
                            writeProblem(request, response, mapper, HttpStatus.FORBIDDEN);
                        }))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.GET, "/actuator/health/liveness", "/actuator/health/readiness")
                        .permitAll()
                        .requestMatchers(HttpMethod.PUT, "/api/v1/admin/stock/{productId}").hasAuthority(ADMIN_ROLE)
                        .requestMatchers(HttpMethod.GET, "/api/v1/admin/stock/{productId}",
                                "/api/v1/admin/stock/{productId}/movements").hasAuthority(ADMIN_ROLE)
                        .requestMatchers(HttpMethod.POST, "/api/v1/admin/stock/{productId}/adjustments")
                        .hasAuthority(ADMIN_ROLE)
                        .anyRequest().denyAll())
                .oauth2ResourceServer(oauth2 -> oauth2
                        .authenticationEntryPoint(unauthorized)
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(authenticationConverter())))
                .addFilterBefore(new RequestCorrelationFilter(), BearerTokenAuthenticationFilter.class)
                .addFilterAfter(new AdminJsonBodyLimitFilter(mapper), AuthorizationFilter.class)
                .build();
    }

    private static Converter<Jwt, ? extends AbstractAuthenticationToken> authenticationConverter() {
        var converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(InventorySecurity::authorities);
        return converter;
    }

    private static List<GrantedAuthority> authorities(Jwt jwt) {
        Object access = jwt.getClaim("resource_access");
        if (!(access instanceof Map<?, ?> clients)
                || !(clients.get("inventory-service") instanceof Map<?, ?> inventory)
                || !(inventory.get("roles") instanceof List<?> roles)) return List.of();
        return roles.stream().filter(ADMIN_ROLE::equals)
                .map(role -> (GrantedAuthority) new SimpleGrantedAuthority(ADMIN_ROLE)).distinct().toList();
    }

    static void writeProblem(HttpServletRequest request, HttpServletResponse response,
                             ObjectMapper mapper, HttpStatus status)
            throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        var problem = ProblemDetail.forStatus(status);
        problem.setTitle(status.getReasonPhrase());
        problem.setProperty("correlationId", RequestCorrelationFilter.id(request));
        mapper.writeValue(response.getOutputStream(), problem);
    }
}
