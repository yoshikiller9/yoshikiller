package com.yoshikiller.excel;

import java.util.List;
import java.util.Map;

/**
 * Receives valid rows in batches of {@link ExcelSchema#batchSize()} so the caller can insert them
 * (e.g. JDBC batch insert) without the whole sheet ever living in memory.
 * Each map is keyed by header name; values are trimmed strings, {@code null} for empty cells.
 */
@FunctionalInterface
public interface RowBatchConsumer {

    void accept(List<Map<String, String>> rows) throws Exception;
}
