package com.xbank.opf.party.infrastructure.adapter.out.persistence;

import com.xbank.opf.party.domain.model.SpendLedger;
import java.math.BigDecimal;
import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;
import org.springframework.data.mongodb.core.mapping.Document;

@Document(collection = "vrp_spend_ledgers")
public class SpendLedgerDocument {

    @Id
    private String consentId;

    private String periodKey;
    private BigDecimal periodicLimitAmount;
    private BigDecimal cumulativeSpentAmount;
    private String currency;

    @Version
    private Long version;

    private Instant updatedAt;

    public SpendLedgerDocument() {
    }

    public static SpendLedgerDocument fromDomain(SpendLedger ledger) {
        SpendLedgerDocument doc = new SpendLedgerDocument();
        doc.consentId = ledger.consentId();
        doc.periodKey = ledger.periodKey();
        doc.periodicLimitAmount = ledger.periodicLimitAmount();
        doc.cumulativeSpentAmount = ledger.cumulativeSpentAmount();
        doc.currency = ledger.currency();
        doc.version = ledger.version();
        doc.updatedAt = ledger.updatedAt();
        return doc;
    }

    public SpendLedger toDomain() {
        return new SpendLedger(
                consentId,
                periodKey,
                periodicLimitAmount,
                cumulativeSpentAmount,
                currency,
                version == null ? 0L : version,
                updatedAt
        );
    }

    public String getConsentId() {
        return consentId;
    }

    public String getPeriodKey() {
        return periodKey;
    }

    public Long getVersion() {
        return version;
    }

    public void setVersion(Long version) {
        this.version = version;
    }
}
