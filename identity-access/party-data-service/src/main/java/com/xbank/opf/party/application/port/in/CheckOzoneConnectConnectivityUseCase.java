package com.xbank.opf.party.application.port.in;

import com.xbank.opf.party.domain.model.OzoneConnectEchoCertResponse;
import com.xbank.opf.party.domain.model.OzoneConnectHelloResponse;
import com.xbank.opf.party.domain.model.PresentedCertificateMetadata;

/**
 * Inbound application port for Ozone Connect v2.1 connectivity endpoints (GET /hello, GET /hello-mtls, GET /echo-cert).
 */
public interface CheckOzoneConnectConnectivityUseCase {

    OzoneConnectHelloResponse hello();

    OzoneConnectHelloResponse helloMtls(PresentedCertificateMetadata certificate);

    OzoneConnectEchoCertResponse echoCertificate(PresentedCertificateMetadata certificate);
}
