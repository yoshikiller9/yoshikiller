package com.yoshikiller.excel;

import java.util.List;

/**
 * @param headerValid     false means data rows were not read at all
 * @param dataRows        non-empty data rows read
 * @param validRows       data rows that passed every rule (these were handed to the consumer)
 * @param errorCount      total errors found, including ones beyond {@link #errors()}
 * @param errors          at most {@link ExcelSchema#maxErrors()} errors
 * @param aborted         true when reading stopped early (bad header or row limit exceeded)
 */
public record ValidationResult(
        boolean headerValid,
        long dataRows,
        long validRows,
        long errorCount,
        List<ValidationError> errors,
        boolean aborted) {

    public boolean isValid() {
        return headerValid && !aborted && errorCount == 0;
    }

    public boolean errorsTruncated() {
        return errorCount > errors.size();
    }
}
