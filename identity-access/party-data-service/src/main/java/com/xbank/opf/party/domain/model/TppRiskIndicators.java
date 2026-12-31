package com.xbank.opf.party.domain.model;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Structured UAE Open Finance v2.1 AML and fraud risk indicators supplied by a TPP on payment initiation.
 */
public record TppRiskIndicators(
        String deviceFingerprint,
        String psuIpAddress,
        String geoLocationCountry,
        String channel,
        int tppRiskScore,
        boolean velocityAnomaly,
        boolean newBeneficiary,
        boolean highRiskJurisdiction,
        boolean accountTakeoverSuspected,
        boolean sanctionsWatchlistHit,
        int customerSessionAgeSeconds
) {

    private static final Pattern ISO_COUNTRY = Pattern.compile("^[A-Z]{2}$");
    private static final Set<String> ALLOWED_CHANNELS = Set.of("MOBILE_APP", "WEB", "API_AGENT");

    public TppRiskIndicators {
        deviceFingerprint = requireText("deviceFingerprint", deviceFingerprint);
        psuIpAddress = requireText("psuIpAddress", psuIpAddress);
        String country = requireText("geoLocationCountry", geoLocationCountry).toUpperCase(Locale.ROOT);
        if (!ISO_COUNTRY.matcher(country).matches()) {
            throw AmlFraudMonitoringException.badRequest(
                    "INVALID_RISK_INDICATORS",
                    "geoLocationCountry must be a 2-letter ISO-3166 alpha-2 code"
            );
        }
        geoLocationCountry = country;

        String normChannel = requireText("channel", channel).toUpperCase(Locale.ROOT);
        if (!ALLOWED_CHANNELS.contains(normChannel)) {
            throw AmlFraudMonitoringException.badRequest(
                    "INVALID_RISK_INDICATORS",
                    "channel must be one of MOBILE_APP, WEB, API_AGENT"
            );
        }
        channel = normChannel;

        if (tppRiskScore < 0 || tppRiskScore > 100) {
            throw AmlFraudMonitoringException.badRequest(
                    "INVALID_RISK_INDICATORS",
                    "tppRiskScore must be between 0 and 100"
            );
        }
        if (customerSessionAgeSeconds < 0) {
            throw AmlFraudMonitoringException.badRequest(
                    "INVALID_RISK_INDICATORS",
                    "customerSessionAgeSeconds must be >= 0"
            );
        }
    }

    private static String requireText(String field, String value) {
        if (value == null || value.isBlank()) {
            throw AmlFraudMonitoringException.badRequest("INVALID_RISK_INDICATORS", field + " must not be blank");
        }
        return value.trim();
    }
}
