package com.xbank.opf.acl.infrastructure.adapter.in.web;

import com.xbank.opf.acl.domain.model.AclSliceStatus;
import org.springframework.http.HttpStatus;

final class AclSliceHttpStatus {
    private AclSliceHttpStatus() {
    }

    static HttpStatus from(AclSliceStatus status) {
        return switch (status) {
            case PERMITTED -> HttpStatus.OK;
            case BUSINESS_REJECTED -> HttpStatus.FORBIDDEN;
            case TECHNICAL_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
        };
    }
}
