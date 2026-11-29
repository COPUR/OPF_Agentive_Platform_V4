package com.xbank.opf.party.infrastructure.adapter.out.persistence;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

@Document(collection = "partyProfiles")
public class PartyProfileDocument {

    @Id
    private String id;

    @Indexed(unique = true)
    private String nationalId;

    private String fullName;
    private String customerSegment;
    private Instant updatedAt;

    public PartyProfileDocument() {
    }

    public PartyProfileDocument(
            String id,
            String nationalId,
            String fullName,
            String customerSegment,
            Instant updatedAt
    ) {
        this.id = id;
        this.nationalId = nationalId;
        this.fullName = fullName;
        this.customerSegment = customerSegment;
        this.updatedAt = updatedAt;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getNationalId() {
        return nationalId;
    }

    public void setNationalId(String nationalId) {
        this.nationalId = nationalId;
    }

    public String getFullName() {
        return fullName;
    }

    public void setFullName(String fullName) {
        this.fullName = fullName;
    }

    public String getCustomerSegment() {
        return customerSegment;
    }

    public void setCustomerSegment(String customerSegment) {
        this.customerSegment = customerSegment;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }
}
