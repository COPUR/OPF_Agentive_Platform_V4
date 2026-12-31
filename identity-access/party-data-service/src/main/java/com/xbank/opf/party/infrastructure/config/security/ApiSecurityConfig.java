package com.xbank.opf.party.infrastructure.config.security;

import com.xbank.opf.party.infrastructure.config.PartyModuleProperties;
import java.util.LinkedHashSet;
import java.util.Set;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.security.oauth2.server.resource.autoconfigure.OAuth2ResourceServerProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtDecoders;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
@EnableMethodSecurity
@EnableConfigurationProperties(PartyModuleProperties.class)
public class ApiSecurityConfig {
    @Bean
    OpenFinanceSecurityProperties openFinanceSecurityProperties(PartyModuleProperties moduleProperties) {
        return moduleProperties.getSecurity();
    }

    @Bean
    SecurityFilterChain apiSecurityFilterChain(
            HttpSecurity http,
            PartyModuleProperties moduleProperties,
            OpenFinanceSecurityProperties properties,
            OpenFinanceJwtAuthenticationConverter jwtAuthenticationConverter,
            MtlsCertificateBindingValidator mtlsValidator
    ) throws Exception {
        Set<String> consentAuthorizeIdentityTypes = new LinkedHashSet<>(properties.getInternalIdentityTypes());
        consentAuthorizeIdentityTypes.addAll(properties.getCustomerIdentityTypes());

        JwtClaimAuthorizationManager consentAuthorizeManager = new JwtClaimAuthorizationManager(
                properties,
                properties.getInternalAudience(),
                consentAuthorizeIdentityTypes,
                Set.of("SCOPE_internal:consent.manage"),
                java.time.Clock.systemUTC(),
                mtlsValidator
        );
        JwtClaimAuthorizationManager consentManager = new JwtClaimAuthorizationManager(
                properties,
                properties.getInternalAudience(),
                properties.getInternalIdentityTypes(),
                Set.of("SCOPE_internal:consent.manage"),
                java.time.Clock.systemUTC(),
                mtlsValidator
        );
        JwtClaimAuthorizationManager tppProvisioningManager = new JwtClaimAuthorizationManager(
                properties,
                properties.getInternalAudience(),
                properties.getInternalIdentityTypes(),
                Set.of("SCOPE_internal:tpp.provision"),
                java.time.Clock.systemUTC(),
                mtlsValidator
        );
        JwtClaimAuthorizationManager developerPortalManager = new JwtClaimAuthorizationManager(
                properties,
                properties.getDeveloperAudience(),
                properties.getTppIdentityTypes(),
                Set.of("SCOPE_portal:tpp.apply"),
                java.time.Clock.systemUTC(),
                mtlsValidator
        );
        Set<String> sandboxIdentityTypes = new LinkedHashSet<>(properties.getTppIdentityTypes());
        sandboxIdentityTypes.add("INTERNAL_OPERATOR");
        JwtClaimAuthorizationManager developerSandboxManager = new JwtClaimAuthorizationManager(
                properties,
                properties.getDeveloperAudience(),
                sandboxIdentityTypes,
                Set.of("SCOPE_portal:tpp.apply"),
                java.time.Clock.systemUTC(),
                mtlsValidator
        );
        JwtClaimAuthorizationManager openFinanceAispManager = new JwtClaimAuthorizationManager(
                properties,
                properties.getOpenFinanceAudience(),
                properties.getTppIdentityTypes(),
                Set.of("SCOPE_openfinance:accounts.read"),
                java.time.Clock.systemUTC(),
                mtlsValidator
        );
        JwtClaimAuthorizationManager openFinanceVrpManager = new JwtClaimAuthorizationManager(
                properties,
                properties.getOpenFinanceAudience(),
                properties.getTppIdentityTypes(),
                Set.of("SCOPE_openfinance:payments"),
                java.time.Clock.systemUTC(),
                mtlsValidator
        );
        JwtClaimAuthorizationManager openFinanceInsuranceManager = new JwtClaimAuthorizationManager(
                properties,
                properties.getOpenFinanceAudience(),
                properties.getTppIdentityTypes(),
                Set.of("SCOPE_openfinance:insurance"),
                java.time.Clock.systemUTC(),
                mtlsValidator
        );
        JwtClaimAuthorizationManager openFinanceFxManager = new JwtClaimAuthorizationManager(
                properties,
                properties.getOpenFinanceAudience(),
                properties.getTppIdentityTypes(),
                Set.of("SCOPE_openfinance:fx"),
                java.time.Clock.systemUTC(),
                mtlsValidator
        );
        JwtClaimAuthorizationManager openFinanceWebhooksManager = new JwtClaimAuthorizationManager(
                properties,
                properties.getOpenFinanceAudience(),
                properties.getTppIdentityTypes(),
                Set.of("SCOPE_openfinance:webhooks"),
                java.time.Clock.systemUTC(),
                mtlsValidator
        );
        Set<String> humanQuoteIdentityTypes = new LinkedHashSet<>(properties.getCustomerIdentityTypes());
        humanQuoteIdentityTypes.add("INTERNAL_OPERATOR");
        JwtClaimAuthorizationManager humanQuoteAcceptManager = new JwtClaimAuthorizationManager(
                properties,
                properties.getInternalAudience(),
                humanQuoteIdentityTypes,
                Set.of("SCOPE_internal:consent.manage"),
                java.time.Clock.systemUTC(),
                mtlsValidator
        );
        JwtClaimAuthorizationManager ozoneSloWriteManager = new JwtClaimAuthorizationManager(
                properties,
                properties.getInternalAudience(),
                properties.getInternalIdentityTypes(),
                Set.of("SCOPE_internal:slo.write"),
                java.time.Clock.systemUTC(),
                mtlsValidator
        );
        JwtClaimAuthorizationManager ozoneSloOperatorManager = new JwtClaimAuthorizationManager(
                properties,
                properties.getInternalAudience(),
                moduleProperties.getOzoneSlo().getOperatorIdentityTypes(),
                Set.of("SCOPE_internal:slo.read"),
                java.time.Clock.systemUTC(),
                mtlsValidator
        );

        return http
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers("/actuator/health", "/actuator/health/**", "/error").permitAll()
                        .requestMatchers(HttpMethod.POST, "/internal/keycloak/provision")
                        .access(tppProvisioningManager)
                        .requestMatchers(HttpMethod.POST, "/internal/sca/consent/*/authorize")
                        .access(consentAuthorizeManager)
                        .requestMatchers(HttpMethod.POST, "/internal/sca/insurance/quotes/*/accept")
                        .access(humanQuoteAcceptManager)
                        .requestMatchers(HttpMethod.POST, "/internal/sca/fx/remittances/*/hitl-approve")
                        .access(humanQuoteAcceptManager)
                        .requestMatchers(HttpMethod.POST, "/internal/sca/ozone-slo/samples")
                        .access(ozoneSloWriteManager)
                        .requestMatchers(HttpMethod.POST, "/internal/sca/ozone-slo/releases/stage")
                        .access(ozoneSloOperatorManager)
                        .requestMatchers(HttpMethod.GET, "/internal/sca/ozone-slo/report", "/portal/ozone-slo/report")
                        .access(ozoneSloOperatorManager)
                        .requestMatchers("/internal/sca/**").access(consentManager)
                        .requestMatchers("/portal/sandbox/**").access(developerSandboxManager)
                        .requestMatchers(HttpMethod.POST, "/souq/tpps/**").access(developerPortalManager)
                        .requestMatchers("/souq/trust-framework/**").access(developerPortalManager)
                        .requestMatchers(HttpMethod.GET,
                                "/open-banking/v3.1/aisp/accounts",
                                "/open-banking/v3.1/aisp/accounts/*/balances",
                                "/open-banking/v3.1/aisp/accounts/*/transactions")
                        .access(openFinanceAispManager)
                        .requestMatchers("/open-banking/v3.1/aisp/consents/**").access(openFinanceAispManager)
                        .requestMatchers("/open-banking/v3.1/vrp/**").access(openFinanceVrpManager)
                        .requestMatchers("/open-banking/v3.1/pisp/**").access(openFinanceVrpManager)
                        .requestMatchers("/internal/sca/vrp/**").access(consentManager)
                        .requestMatchers("/open-banking/v3.1/bulk/**").access(openFinanceVrpManager)
                        .requestMatchers("/internal/sca/bulk/**").access(consentManager)
                        .requestMatchers("/open-banking/v3.1/insurance/**").access(openFinanceInsuranceManager)
                        .requestMatchers("/open-banking/v3.1/fx/**").access(openFinanceFxManager)
                        .requestMatchers("/open-banking/v3.1/webhooks/**").access(openFinanceWebhooksManager)
                        .anyRequest().authenticated())
                .oauth2ResourceServer(oauth2 -> oauth2.jwt(jwt -> jwt
                        .jwtAuthenticationConverter(jwtAuthenticationConverter)))
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .cors(Customizer.withDefaults())
                .build();
    }

    @Bean
    OpenFinanceJwtAuthenticationConverter jwtAuthenticationConverter(OpenFinanceSecurityProperties properties) {
        return new OpenFinanceJwtAuthenticationConverter(properties);
    }

    @Bean
    MtlsCertificateBindingValidator mtlsCertificateBindingValidator(OpenFinanceSecurityProperties properties) {
        return new MtlsCertificateBindingValidator(properties.getAllowedMeshSpiffePrincipals());
    }

    @Bean
    @ConditionalOnMissingBean(JwtDecoder.class)
    JwtDecoder jwtDecoder(
            OpenFinanceSecurityProperties properties,
            OAuth2ResourceServerProperties resourceServerProperties
    ) {
        String jwkSetUri = resourceServerProperties.getJwt().getJwkSetUri();
        if (jwkSetUri != null && !jwkSetUri.isBlank()) {
            NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(jwkSetUri).build();
            if (properties.getIssuer() != null && !properties.getIssuer().isBlank()) {
                decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(properties.getIssuer()));
            }
            return decoder;
        }

        String issuerUri = resourceServerProperties.getJwt().getIssuerUri();
        if (issuerUri != null && !issuerUri.isBlank()) {
            return JwtDecoders.fromIssuerLocation(issuerUri);
        }

        return token -> {
            throw new JwtException(
                    "JWT decoder is not configured. Set spring.security.oauth2.resourceserver.jwt.jwk-set-uri "
                            + "or spring.security.oauth2.resourceserver.jwt.issuer-uri."
            );
        };
    }

    static class SecurityPropertiesBinding extends OpenFinanceSecurityProperties {
    }
}
