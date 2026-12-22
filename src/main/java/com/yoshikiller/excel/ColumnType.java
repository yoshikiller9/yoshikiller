package com.yoshikiller.excel;

public enum ColumnType {
    STRING,
    INTEGER,
    DECIMAL,
    /** Values are normalized to ISO-8601 ({@code yyyy-MM-dd}) before validation. */
    DATE
}
