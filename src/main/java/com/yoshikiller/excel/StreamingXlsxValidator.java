package com.yoshikiller.excel;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.apache.poi.ooxml.util.SAXHelper;
import org.apache.poi.openxml4j.exceptions.OpenXML4JException;
import org.apache.poi.openxml4j.opc.OPCPackage;
import org.apache.poi.openxml4j.opc.PackageAccess;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.util.CellReference;
import org.apache.poi.ss.util.NumberToTextConverter;
import org.apache.poi.xssf.eventusermodel.ReadOnlySharedStringsTable;
import org.apache.poi.xssf.eventusermodel.XSSFReader;
import org.apache.poi.xssf.eventusermodel.XSSFSheetXMLHandler;
import org.apache.poi.xssf.eventusermodel.XSSFSheetXMLHandler.SheetContentsHandler;
import org.apache.poi.xssf.model.StylesTable;
import org.apache.poi.xssf.usermodel.XSSFComment;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.XMLReader;

/**
 * Validates the header and data of the first sheet of an .xlsx file using POI's SAX event API.
 *
 * <p>Unlike {@code new XSSFWorkbook(...)}, which builds an object tree for every cell, this reads one
 * row at a time, so heap usage depends on {@link ExcelSchema#batchSize()} and the shared-strings
 * table, not on the number of rows.
 */
public final class StreamingXlsxValidator {

    private static final List<DateTimeFormatter> DATE_PATTERNS = List.of(
            DateTimeFormatter.ISO_LOCAL_DATE,
            DateTimeFormatter.ofPattern("uuuu/MM/dd"),
            DateTimeFormatter.ofPattern("uuuu.MM.dd"),
            DateTimeFormatter.BASIC_ISO_DATE);

    private final ExcelSchema schema;

    public StreamingXlsxValidator(ExcelSchema schema) {
        this.schema = schema;
    }

    public ValidationResult validate(Path xlsx) throws IOException {
        return validate(xlsx, null);
    }

    /**
     * @param consumer receives rows that passed validation in batches; may be {@code null} to only validate
     */
    public ValidationResult validate(Path xlsx, RowBatchConsumer consumer) throws IOException {
        // Opening from a File keeps the zip on disk; OPCPackage.open(InputStream) would buffer it all in memory.
        try (OPCPackage pkg = OPCPackage.open(xlsx.toFile(), PackageAccess.READ)) {
            XSSFReader reader = new XSSFReader(pkg);
            StylesTable styles = reader.getStylesTable();
            ReadOnlySharedStringsTable strings = new ReadOnlySharedStringsTable(pkg, false);

            XSSFReader.SheetIterator sheets = (XSSFReader.SheetIterator) reader.getSheetsData();
            Collector collector = new Collector(schema, consumer);
            if (!sheets.hasNext()) {
                collector.fileError("시트가 없습니다.");
                return collector.result();
            }
            try (InputStream sheet = sheets.next()) {
                XMLReader parser = SAXHelper.newXMLReader();
                parser.setContentHandler(new XSSFSheetXMLHandler(
                        styles, null, strings, collector, new IsoDateDataFormatter(), false));
                parser.parse(new InputSource(sheet));
            } catch (StopParsingUnchecked ignored) {
                // collector already recorded why it stopped
            }
            collector.finish();
            return collector.result();
        } catch (OpenXML4JException | SAXException e) {
            throw new IOException("xlsx 파일을 읽을 수 없습니다: " + e.getMessage(), e);
        } catch (org.apache.poi.ooxml.POIXMLException | org.apache.poi.openxml4j.exceptions.NotOfficeXmlFileException e) {
            throw new IOException("올바른 xlsx 파일이 아닙니다: " + e.getMessage(), e);
        } catch (javax.xml.parsers.ParserConfigurationException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Copies the stream to a temp file first (e.g. a servlet upload stream), then validates it.
     * Prefer {@link #validate(Path, RowBatchConsumer)} when the upload is already on disk.
     */
    public ValidationResult validate(InputStream in, RowBatchConsumer consumer) throws IOException {
        Path tmp = Files.createTempFile("upload-", ".xlsx");
        try {
            Files.copy(in, tmp, StandardCopyOption.REPLACE_EXISTING);
            return validate(tmp, consumer);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    /**
     * Without this, date cells come back in whatever display format the author picked ("1/2/24", "2024년 1월 2일"...)
     * and numbers come back with display formatting ("1,234", "12%").
     */
    private static final class IsoDateDataFormatter extends DataFormatter {
        private static final Pattern FORMAT_LITERALS = Pattern.compile("\"[^\"]*\"|\\\\.");

        private final Map<String, Boolean> dateFormatCache = new HashMap<>();

        @Override
        public String formatRawCellContents(double value, int formatIndex, String formatString) {
            if (isDateFormat(formatIndex, formatString) && DateUtil.isValidExcelDate(value)) {
                LocalDateTime dt = DateUtil.getLocalDateTime(value);
                return dt.toLocalTime().equals(LocalTime.MIDNIGHT) ? dt.toLocalDate().toString() : dt.toString();
            }
            return NumberToTextConverter.toText(value);
        }

        /** POI rejects formats with non-CJK literals such as {@code yyyy"년" m"월" d"일"}, so retry without literals. */
        private boolean isDateFormat(int formatIndex, String formatString) {
            if (DateUtil.isADateFormat(formatIndex, formatString)) {
                return true;
            }
            if (formatString == null) {
                return false;
            }
            return dateFormatCache.computeIfAbsent(formatString, f -> {
                String stripped = FORMAT_LITERALS.matcher(f).replaceAll(" ");
                return !stripped.isBlank() && DateUtil.isADateFormat(formatIndex, stripped);
            });
        }
    }

    private static final class Collector implements SheetContentsHandler {
        private final ExcelSchema schema;
        private final RowBatchConsumer consumer;
        private final ColumnRule[] rules;

        /** Excel column index -> position in {@link #rules}, or absent when the column is ignored. */
        private final Map<Integer, Integer> columnToRule = new HashMap<>();
        private final String[] columnLetters;
        private final String[] values;

        private final List<ValidationError> errors = new ArrayList<>();
        private final List<Map<String, String>> batch;
        private long errorCount;
        private long dataRows;
        private long validRows;
        private boolean headerSeen;
        private boolean headerValid;
        private boolean aborted;

        private int currentRow;
        private int nextColumn;
        private boolean rowHasValue;
        private final Map<Integer, String> headerCells = new LinkedHashMap<>();

        Collector(ExcelSchema schema, RowBatchConsumer consumer) {
            this.schema = schema;
            this.consumer = consumer;
            this.rules = schema.columns().values().toArray(new ColumnRule[0]);
            this.columnLetters = new String[rules.length];
            this.values = new String[rules.length];
            this.batch = new ArrayList<>(consumer == null ? 0 : schema.batchSize());
        }

        @Override
        public void startRow(int rowNum) {
            if (!headerSeen && rowNum > schema.headerRowIndex()) {
                fileError("헤더 행(" + (schema.headerRowIndex() + 1) + "행)이 비어 있습니다.");
                stop();
            }
            currentRow = rowNum;
            nextColumn = 0;
            rowHasValue = false;
            Arrays.fill(values, null);
        }

        @Override
        public void cell(String cellReference, String formattedValue, XSSFComment comment) {
            int col = cellReference == null ? nextColumn : columnIndex(cellReference);
            nextColumn = col + 1;
            if (currentRow < schema.headerRowIndex()) {
                return;
            }
            String value = formattedValue == null ? null : formattedValue.strip();
            if (value != null && value.isEmpty()) {
                value = null;
            }
            if (currentRow == schema.headerRowIndex()) {
                if (value != null) {
                    headerCells.put(col, value);
                }
                return;
            }
            Integer pos = columnToRule.get(col);
            if (pos != null && value != null) {
                values[pos] = value;
                rowHasValue = true;
            }
        }

        @Override
        public void endRow(int rowNum) {
            if (rowNum < schema.headerRowIndex()) {
                return;
            }
            if (rowNum == schema.headerRowIndex()) {
                checkHeader();
                return;
            }
            if (!rowHasValue) {
                return;
            }
            dataRows++;
            if (dataRows > schema.maxDataRows()) {
                addError(new ValidationError(rowNum + 1L, null, null,
                        "데이터 행이 최대 " + schema.maxDataRows() + "행을 초과합니다."));
                stop();
            }
            checkRow(rowNum);
        }

        private void checkHeader() {
            headerSeen = true;
            Set<String> seen = new HashSet<>();
            long headerRow = schema.headerRowIndex() + 1L;
            for (Map.Entry<Integer, String> e : headerCells.entrySet()) {
                String name = e.getValue();
                String ref = CellReference.convertNumToColString(e.getKey()) + headerRow;
                if (!seen.add(name)) {
                    addError(new ValidationError(headerRow, name, ref, "헤더가 중복되었습니다."));
                    continue;
                }
                ColumnRule rule = schema.columns().get(name);
                if (rule == null) {
                    if (!schema.allowUnknownColumns()) {
                        addError(new ValidationError(headerRow, name, ref, "알 수 없는 헤더입니다."));
                    }
                    continue;
                }
                int pos = indexOf(rule);
                columnToRule.put(e.getKey(), pos);
                columnLetters[pos] = CellReference.convertNumToColString(e.getKey());
            }
            for (ColumnRule rule : rules) {
                if (!seen.contains(rule.header())) {
                    addError(new ValidationError(headerRow, rule.header(), null, "필수 헤더가 없습니다."));
                }
            }
            headerValid = errorCount == 0;
            headerCells.clear();
            if (!headerValid) {
                stop();
            }
        }

        private void checkRow(int rowNum) {
            long excelRow = rowNum + 1L;
            boolean ok = true;
            for (int i = 0; i < rules.length; i++) {
                ColumnRule rule = rules[i];
                String raw = values[i];
                String ref = columnLetters[i] + excelRow;
                if (raw == null) {
                    if (rule.required()) {
                        ok = false;
                        addError(new ValidationError(excelRow, rule.header(), ref, "필수 값이 비어 있습니다."));
                    }
                    continue;
                }
                String normalized = normalize(rule.type(), raw);
                if (normalized == null) {
                    ok = false;
                    addError(new ValidationError(excelRow, rule.header(), ref,
                            typeLabel(rule.type()) + " 형식이 아닙니다: '" + abbreviate(raw) + "'"));
                    continue;
                }
                if (rule.maxLength() >= 0 && normalized.length() > rule.maxLength()) {
                    ok = false;
                    addError(new ValidationError(excelRow, rule.header(), ref,
                            "최대 " + rule.maxLength() + "자를 초과합니다 (" + normalized.length() + "자)."));
                    continue;
                }
                if (rule.pattern() != null && !rule.pattern().matcher(normalized).matches()) {
                    ok = false;
                    addError(new ValidationError(excelRow, rule.header(), ref,
                            "형식이 올바르지 않습니다: '" + abbreviate(raw) + "'"));
                    continue;
                }
                values[i] = normalized;
            }
            if (!ok) {
                return;
            }
            validRows++;
            if (consumer != null) {
                Map<String, String> row = new LinkedHashMap<>(rules.length * 2);
                for (int i = 0; i < rules.length; i++) {
                    row.put(rules[i].header(), values[i]);
                }
                batch.add(row);
                if (batch.size() >= schema.batchSize()) {
                    flush();
                }
            }
        }

        void finish() {
            if (!headerSeen && !aborted) {
                fileError("헤더 행을 찾을 수 없습니다 (빈 시트).");
            }
            if (!aborted) {
                flush();
            }
        }

        private void flush() {
            if (consumer == null || batch.isEmpty()) {
                return;
            }
            try {
                consumer.accept(new ArrayList<>(batch));
            } catch (Exception e) {
                throw new ExcelProcessingException("행 처리 중 오류가 발생했습니다.", e);
            } finally {
                batch.clear();
            }
        }

        void fileError(String message) {
            addError(new ValidationError(schema.headerRowIndex() + 1L, null, null, message));
            aborted = true;
        }

        private void stop() {
            aborted = true;
            throw new StopParsingUnchecked();
        }

        private void addError(ValidationError error) {
            errorCount++;
            if (errors.size() < schema.maxErrors()) {
                errors.add(error);
            }
        }

        private int indexOf(ColumnRule rule) {
            for (int i = 0; i < rules.length; i++) {
                if (rules[i] == rule) {
                    return i;
                }
            }
            throw new IllegalStateException();
        }

        ValidationResult result() {
            return new ValidationResult(headerValid, dataRows, validRows, errorCount, List.copyOf(errors), aborted);
        }
    }

    /** SheetContentsHandler methods cannot throw checked exceptions, so stopping is signalled with this. */
    private static final class StopParsingUnchecked extends RuntimeException {
        StopParsingUnchecked() {
            super(null, null, false, false);
        }
    }

    static String normalize(ColumnType type, String raw) {
        switch (type) {
            case STRING:
                return raw;
            case INTEGER: {
                BigDecimal d = parseDecimal(raw);
                if (d == null) {
                    return null;
                }
                try {
                    return d.toBigIntegerExact().toString();
                } catch (ArithmeticException e) {
                    return null;
                }
            }
            case DECIMAL: {
                BigDecimal d = parseDecimal(raw);
                return d == null ? null : d.stripTrailingZeros().toPlainString();
            }
            case DATE:
                return parseDate(raw);
            default:
                throw new IllegalArgumentException(type.toString());
        }
    }

    private static BigDecimal parseDecimal(String raw) {
        try {
            return new BigDecimal(raw.replace(",", ""));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String parseDate(String raw) {
        String s = raw;
        int t = s.indexOf('T');
        if (t > 0) {
            try {
                return LocalDateTime.parse(s).toLocalDate().toString();
            } catch (DateTimeParseException e) {
                return null;
            }
        }
        for (DateTimeFormatter f : DATE_PATTERNS) {
            try {
                return LocalDate.parse(s, f.withResolverStyle(java.time.format.ResolverStyle.STRICT)).toString();
            } catch (DateTimeParseException ignored) {
                // try next pattern
            }
        }
        return null;
    }

    private static String typeLabel(ColumnType type) {
        return switch (type) {
            case STRING -> "문자";
            case INTEGER -> "정수";
            case DECIMAL -> "숫자";
            case DATE -> "날짜(yyyy-MM-dd)";
        };
    }

    private static String abbreviate(String s) {
        return s.length() <= 50 ? s : s.substring(0, 50) + "…";
    }

    private static int columnIndex(String cellReference) {
        int col = 0;
        for (int i = 0; i < cellReference.length(); i++) {
            char c = cellReference.charAt(i);
            if (c < 'A' || c > 'Z') {
                break;
            }
            col = col * 26 + (c - 'A' + 1);
        }
        return col - 1;
    }
}
