package com.xbank.opf.party.infrastructure.adapter.out.idp;

import com.xbank.opf.party.domain.port.out.IdpClient;
import com.xbank.opf.party.domain.port.out.IdpClientProvisioningPort;
import com.xbank.opf.party.domain.port.out.TppClientProvisioningRequest;
import java.security.SecureRandom;
import java.time.Clock;
import java.util.Base64;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "opf.idp.provider", havingValue = "local", matchIfMissing = true)
public class LocalIdpClientProvisioningAdapter implements IdpClientProvisioningPort {
    private final SecureRandom secureRandom = new SecureRandom();
    private final Clock clock;

    public LocalIdpClientProvisioningAdapter() {
        this(Clock.systemUTC());
    }

    LocalIdpClientProvisioningAdapter(Clock clock) {
        this.clock = clock;
    }

    @Override
    public IdpClient provisionClient(TppClientProvisioningRequest request) {
        return new IdpClient(
                "local-idp",
                clientIdFor(request),
                randomSecret(),
                clock.instant()
        );
    }

    private String clientIdFor(TppClientProvisioningRequest request) {
        String normalizedName = request.tppName().toLowerCase()
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("(^-|-$)", "");
        String suffix = request.applicationId().replace("tpp-", "");
        if (suffix.length() > 12) {
            suffix = suffix.substring(0, 12);
        }
        return "tpp-" + normalizedName + "-" + suffix;
    }

    private String randomSecret() {
        byte[] secret = new byte[32];
        secureRandom.nextBytes(secret);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(secret);
    }
}
