package com.xbank.opf.party.domain.model;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

public record BulkPayrollBatch(
        String batchId,
        String consentId,
        String idempotencyKey,
        String batchReference,
        BulkFileFormat fileFormat,
        String declaredFileHash,
        String auditedFileHash,
        List<BulkPaymentItem> items,
        BulkBatchStatus status,
        List<String> approverIds,
        BigDecimal totalAmount,
        String requestFingerprint,
        long version,
        Instant createdAt,
        Instant updatedAt
) {
    public BulkPayrollBatch {
        batchId = requireNonBlank(batchId, "batchId");
        consentId = requireNonBlank(consentId, "consentId");
        idempotencyKey = requireNonBlank(idempotencyKey, "idempotencyKey");
        batchReference = requireNonBlank(batchReference, "batchReference");
        requirePresent(fileFormat, "fileFormat is required");
        declaredFileHash = requireNonBlank(declaredFileHash, "declaredFileHash").toLowerCase(Locale.ROOT);
        auditedFileHash = requireNonBlank(auditedFileHash, "auditedFileHash").toLowerCase(Locale.ROOT);
        requirePresent(items, "items are required");
        if (items.isEmpty()) {
            throw new IllegalArgumentException("items must not be empty");
        }
        items = List.copyOf(items);
        requirePresent(status, "status is required");
        approverIds = approverIds == null ? List.of() : List.copyOf(approverIds);
        requirePresent(totalAmount, "totalAmount is required");
        requestFingerprint = requireNonBlank(requestFingerprint, "requestFingerprint");
        requirePresent(createdAt, "createdAt is required");
        requirePresent(updatedAt, "updatedAt is required");
    }

    public static BulkPayrollBatch prepare(
            String batchId,
            String consentId,
            String idempotencyKey,
            String batchReference,
            BulkFileFormat fileFormat,
            String declaredFileHash,
            List<BulkPaymentItem> items,
            Instant now
    ) {
        String auditedHash = computeCanonicalFileHash(fileFormat, batchReference, items);
        BigDecimal total = items.stream()
                .map(BulkPaymentItem::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        String normalizedDeclared = requireNonBlank(declaredFileHash, "declaredFileHash").toLowerCase(Locale.ROOT);
        if (!normalizedDeclared.equals(auditedHash)) {
            throw new BulkFileHashMismatchException(
                    "Declared file SHA-256 hash does not match audited canonical payload digest");
        }
        return new BulkPayrollBatch(
                batchId,
                consentId,
                idempotencyKey,
                batchReference,
                fileFormat,
                normalizedDeclared,
                auditedHash,
                items,
                BulkBatchStatus.PREPARED,
                List.of(),
                total,
                computeRequestFingerprint(batchReference, fileFormat, normalizedDeclared, items),
                1L,
                now,
                now
        );
    }

    public static String computeCanonicalFileHash(
            BulkFileFormat format,
            String batchReference,
            List<BulkPaymentItem> items
    ) {
        requirePresent(format, "fileFormat is required");
        String ref = requireNonBlank(batchReference, "batchReference");
        requirePresent(items, "items are required");
        if (items.isEmpty()) {
            throw new IllegalArgumentException("items must not be empty");
        }
        StringBuilder canonical = new StringBuilder();
        canonical.append(format.name()).append('|').append(ref);
        for (BulkPaymentItem item : items) {
            canonical.append('\n')
                    .append(item.itemId()).append('|')
                    .append(item.creditorName()).append('|')
                    .append(item.creditorIban()).append('|')
                    .append(item.amount().stripTrailingZeros().toPlainString()).append('|')
                    .append(item.currency());
        }
        return sha256Hex(canonical.toString());
    }

    public static String computeRequestFingerprint(
            String batchReference,
            BulkFileFormat fileFormat,
            String declaredFileHash,
            List<BulkPaymentItem> items
    ) {
        String normalizedDeclared = requireNonBlank(declaredFileHash, "declaredFileHash").toLowerCase(Locale.ROOT);
        String canonical = computeCanonicalFileHash(fileFormat, batchReference, items);
        return sha256Hex(normalizedDeclared + "|" + canonical);
    }

    public BulkPayrollBatch applyCopResults(List<BulkPaymentItem> assessedItems, Instant now) {
        if (status != BulkBatchStatus.PREPARED) {
            throw new BulkStateConflictException("CoP verification is only allowed from PREPARED state: " + batchId);
        }
        boolean blocked = assessedItems.stream()
                .anyMatch(item -> item.copResult() == CopMatchResult.NO_MATCH);
        BulkBatchStatus nextStatus = blocked ? BulkBatchStatus.BLOCKED : BulkBatchStatus.COP_VERIFIED;
        return new BulkPayrollBatch(
                batchId,
                consentId,
                idempotencyKey,
                batchReference,
                fileFormat,
                declaredFileHash,
                auditedFileHash,
                assessedItems,
                nextStatus,
                approverIds,
                totalAmount,
                requestFingerprint,
                version + 1,
                createdAt,
                now
        );
    }

    public BulkPayrollBatch addApproval(String operatorId, Instant now) {
        String operator = requireNonBlank(operatorId, "operatorId");
        if (status == BulkBatchStatus.BLOCKED) {
            throw new BulkCopRejectedException("Blocked batch cannot be approved after CoP NO_MATCH: " + batchId);
        }
        if (status != BulkBatchStatus.COP_VERIFIED) {
            throw new BulkStateConflictException(
                    "Dual approval requires COP_VERIFIED status (current=" + status + "): " + batchId);
        }
        if (approverIds.contains(operator)) {
            throw new BulkStateConflictException(
                    "Dual approval requires two distinct internal operators: " + operator);
        }
        List<String> updatedApprovers = new ArrayList<>(approverIds);
        updatedApprovers.add(operator);
        return new BulkPayrollBatch(
                batchId,
                consentId,
                idempotencyKey,
                batchReference,
                fileFormat,
                declaredFileHash,
                auditedFileHash,
                items,
                status,
                updatedApprovers,
                totalAmount,
                requestFingerprint,
                version + 1,
                createdAt,
                now
        );
    }

    public BulkPayrollBatch execute(Instant now) {
        if (status == BulkBatchStatus.BLOCKED) {
            throw new BulkCopRejectedException("Batch blocked due to Confirmation of Payee NO_MATCH: " + batchId);
        }
        if (status != BulkBatchStatus.COP_VERIFIED) {
            throw new BulkStateConflictException("Batch cannot execute from state " + status + ": " + batchId);
        }
        if (approverIds.size() < 2) {
            throw new BulkStateConflictException(
                    "Batch execution requires 2 distinct internal operator approvals (have " + approverIds.size() + ")");
        }
        List<BulkPaymentItem> settledItems = items.stream()
                .map(BulkPaymentItem::markSettled)
                .toList();
        return new BulkPayrollBatch(
                batchId,
                consentId,
                idempotencyKey,
                batchReference,
                fileFormat,
                declaredFileHash,
                auditedFileHash,
                settledItems,
                BulkBatchStatus.EXECUTED,
                approverIds,
                totalAmount,
                requestFingerprint,
                version + 1,
                createdAt,
                now
        );
    }

    private static String sha256Hex(String payload) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(payload.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                hex.append(Character.forDigit((b >>> 4) & 0xF, 16));
                hex.append(Character.forDigit(b & 0xF, 16));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    private static String requireNonBlank(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value.trim();
    }

    private static <T> T requirePresent(T value, String message) {
        if (value == null) {
            throw new IllegalArgumentException(message);
        }
        return value;
    }
}
