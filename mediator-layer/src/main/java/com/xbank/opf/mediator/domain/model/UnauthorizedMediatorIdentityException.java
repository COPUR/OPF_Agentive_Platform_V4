package com.xbank.opf.mediator.domain.model;

/**
 * Thrown when a caller identity family attempts to invoke a mediator workflow outside its trust boundary.
 */
public class UnauthorizedMediatorIdentityException extends RuntimeException {

    private final MediatorIdentityFamily identityFamily;
    private final String intentType;

    public UnauthorizedMediatorIdentityException(MediatorIdentityFamily identityFamily, String intentType) {
        super("Identity family " + (identityFamily == null ? "MISSING" : identityFamily.name())
                + " is not authorized for mediator intent " + intentType);
        this.identityFamily = identityFamily;
        this.intentType = intentType;
    }

    public MediatorIdentityFamily identityFamily() {
        return identityFamily;
    }

    public String intentType() {
        return intentType;
    }
}
