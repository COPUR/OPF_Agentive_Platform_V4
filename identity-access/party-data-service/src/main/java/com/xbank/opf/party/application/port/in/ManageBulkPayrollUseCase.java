package com.xbank.opf.party.application.port.in;

import com.xbank.opf.party.domain.model.BulkFileFormat;
import com.xbank.opf.party.domain.model.BulkPaymentItem;
import com.xbank.opf.party.domain.model.BulkPayrollBatch;
import java.util.List;

public interface ManageBulkPayrollUseCase {

    BulkPayrollBatch prepareBatch(
            String consentId,
            String idempotencyKey,
            String batchReference,
            BulkFileFormat fileFormat,
            String declaredFileHash,
            List<BulkPaymentItem> items
    );

    BulkPayrollBatch runConfirmationOfPayee(String consentId, String batchId);

    BulkPayrollBatch approveBatch(String batchId, String operatorId);

    BulkPayrollBatch executeBatch(String consentId, String batchId);

    BulkPayrollBatch getReconciliation(String consentId, String batchId);

    List<BulkPayrollBatch> listBatches(String consentId);
}
