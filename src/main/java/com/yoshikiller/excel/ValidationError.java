package com.yoshikiller.excel;

/**
 * @param rowNumber 1-based row number as shown in Excel
 * @param column    header name, or {@code null} for row/file level errors
 * @param cellRef   e.g. {@code "C12"}, or {@code null}
 */
public record ValidationError(long rowNumber, String column, String cellRef, String message) {

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder();
        sb.append(rowNumber).append("행");
        if (cellRef != null) {
            sb.append(" (").append(cellRef).append(')');
        }
        if (column != null) {
            sb.append(" [").append(column).append(']');
        }
        return sb.append(": ").append(message).toString();
    }
}
