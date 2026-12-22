package com.yoshikiller.excel;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class ExcelSchema {

    private final Map<String, ColumnRule> columns;
    private final int headerRowIndex;
    private final boolean allowUnknownColumns;
    private final long maxDataRows;
    private final int maxErrors;
    private final int batchSize;

    private ExcelSchema(Builder b) {
        if (b.columns.isEmpty()) {
            throw new IllegalArgumentException("schema needs at least one column");
        }
        this.columns = new LinkedHashMap<>();
        for (ColumnRule rule : b.columns) {
            if (columns.put(rule.header(), rule) != null) {
                throw new IllegalArgumentException("duplicate column in schema: " + rule.header());
            }
        }
        this.headerRowIndex = b.headerRowIndex;
        this.allowUnknownColumns = b.allowUnknownColumns;
        this.maxDataRows = b.maxDataRows;
        this.maxErrors = b.maxErrors;
        this.batchSize = b.batchSize;
    }

    public static Builder builder() {
        return new Builder();
    }

    public Map<String, ColumnRule> columns() {
        return columns;
    }

    /** 0-based index of the header row in the sheet. */
    public int headerRowIndex() {
        return headerRowIndex;
    }

    public boolean allowUnknownColumns() {
        return allowUnknownColumns;
    }

    public long maxDataRows() {
        return maxDataRows;
    }

    /** Errors past this count are counted but not kept, so a fully broken file cannot exhaust the heap. */
    public int maxErrors() {
        return maxErrors;
    }

    public int batchSize() {
        return batchSize;
    }

    public static final class Builder {
        private final List<ColumnRule> columns = new ArrayList<>();
        private int headerRowIndex = 0;
        private boolean allowUnknownColumns = false;
        private long maxDataRows = 1_000_000;
        private int maxErrors = 1_000;
        private int batchSize = 1_000;

        public Builder column(ColumnRule rule) {
            columns.add(rule);
            return this;
        }

        public Builder column(ColumnRule.Builder rule) {
            return column(rule.build());
        }

        public Builder headerRowIndex(int headerRowIndex) {
            this.headerRowIndex = headerRowIndex;
            return this;
        }

        public Builder allowUnknownColumns(boolean allow) {
            this.allowUnknownColumns = allow;
            return this;
        }

        public Builder maxDataRows(long maxDataRows) {
            this.maxDataRows = maxDataRows;
            return this;
        }

        public Builder maxErrors(int maxErrors) {
            this.maxErrors = maxErrors;
            return this;
        }

        public Builder batchSize(int batchSize) {
            if (batchSize < 1) {
                throw new IllegalArgumentException("batchSize must be >= 1");
            }
            this.batchSize = batchSize;
            return this;
        }

        public ExcelSchema build() {
            return new ExcelSchema(this);
        }
    }
}
