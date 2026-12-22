package com.yoshikiller.excel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StreamingXlsxValidatorTest {

    @TempDir
    Path dir;

    private static ExcelSchema.Builder memberSchema() {
        return ExcelSchema.builder()
                .column(ColumnRule.of("이름").required().maxLength(5))
                .column(ColumnRule.of("나이").type(ColumnType.INTEGER).required())
                .column(ColumnRule.of("가입일").type(ColumnType.DATE))
                .column(ColumnRule.of("이메일").pattern("[^@\\s]+@[^@\\s]+"));
    }

    @Test
    void validFileIsNormalizedAndConsumed() throws Exception {
        Path file = write(wb -> {
            Sheet s = wb.createSheet();
            row(s, 0, "이름", "나이", "가입일", "이메일");
            CellStyle date = wb.createCellStyle();
            date.setDataFormat(wb.createDataFormat().getFormat("yyyy\"년\" m\"월\" d\"일\""));
            CellStyle thousands = wb.createCellStyle();
            thousands.setDataFormat(wb.createDataFormat().getFormat("#,##0"));

            Row r = s.createRow(1);
            r.createCell(0).setCellValue("  홍길동 ");
            r.createCell(1).setCellValue(1234);
            r.getCell(1).setCellStyle(thousands);
            r.createCell(2).setCellValue(LocalDate.of(2024, 3, 5));
            r.getCell(2).setCellStyle(date);
            r.createCell(3).setCellValue("hong@example.com");

            row(s, 2, "김철수", "30", "2024/12/31", null);

            CellStyle escapedDate = wb.createCellStyle();
            escapedDate.setDataFormat(wb.createDataFormat().getFormat("yyyy\\년\\ mm\\월\\ dd\\일"));
            Row r3 = s.createRow(3);
            r3.createCell(0).setCellValue("이영희");
            r3.createCell(1).setCellValue(5);
            r3.createCell(2).setCellValue(LocalDate.of(2023, 11, 30).atTime(14, 30));
            r3.getCell(2).setCellStyle(escapedDate);
        });

        List<Map<String, String>> rows = new ArrayList<>();
        ValidationResult result = new StreamingXlsxValidator(memberSchema().build()).validate(file, rows::addAll);

        assertTrue(result.isValid(), () -> result.errors().toString());
        assertEquals(3, result.dataRows());
        assertEquals(Map.of("이름", "홍길동", "나이", "1234", "가입일", "2024-03-05", "이메일", "hong@example.com"),
                rows.get(0));
        assertEquals("2024-12-31", rows.get(1).get("가입일"));
        assertEquals(null, rows.get(1).get("이메일"));
        assertEquals("2023-11-30", rows.get(2).get("가입일"));
    }

    @Test
    void headerProblemsStopBeforeReadingData() throws Exception {
        Path file = write(wb -> {
            Sheet s = wb.createSheet();
            row(s, 0, "이름", "나이", "나이", "비고");
            row(s, 1, "홍길동", "20", "20", "x");
        });

        List<Map<String, String>> rows = new ArrayList<>();
        ValidationResult result = new StreamingXlsxValidator(memberSchema().build()).validate(file, rows::addAll);

        assertFalse(result.headerValid());
        assertTrue(result.aborted());
        assertEquals(0, result.dataRows());
        assertTrue(rows.isEmpty());
        assertEquals(List.of(
                "1행 (C1) [나이]: 헤더가 중복되었습니다.",
                "1행 (D1) [비고]: 알 수 없는 헤더입니다.",
                "1행 [가입일]: 필수 헤더가 없습니다.",
                "1행 [이메일]: 필수 헤더가 없습니다."), messages(result));
    }

    @Test
    void unknownColumnsCanBeIgnoredAndColumnOrderDoesNotMatter() throws Exception {
        Path file = write(wb -> {
            Sheet s = wb.createSheet();
            row(s, 0, "비고", "이메일", "가입일", "나이", "이름");
            row(s, 1, "무시됨", "a@b.c", "20240101", "7", "영희");
        });

        List<Map<String, String>> rows = new ArrayList<>();
        ValidationResult result = new StreamingXlsxValidator(memberSchema().allowUnknownColumns(true).build())
                .validate(file, rows::addAll);

        assertTrue(result.isValid(), () -> result.errors().toString());
        assertEquals(List.of("이름", "나이", "가입일", "이메일"), List.copyOf(rows.get(0).keySet()));
        assertEquals("2024-01-01", rows.get(0).get("가입일"));
    }

    @Test
    void dataErrorsPointAtCellsAndOnlyValidRowsAreConsumed() throws Exception {
        Path file = write(wb -> {
            Sheet s = wb.createSheet();
            row(s, 0, "이름", "나이", "가입일", "이메일");
            row(s, 1, "정상", "1", null, null);
            row(s, 2, null, "1.5", "2024-02-30", "no-at-sign");
            row(s, 3, null, null, null, null);
            row(s, 4, "이름이너무길다", "abc", null, null);
        });

        List<Map<String, String>> rows = new ArrayList<>();
        ValidationResult result = new StreamingXlsxValidator(memberSchema().build()).validate(file, rows::addAll);

        assertTrue(result.headerValid());
        assertFalse(result.isValid());
        assertEquals(3, result.dataRows(), "blank row 4 is skipped");
        assertEquals(1, result.validRows());
        assertEquals(List.of("정상"), rows.stream().map(r -> r.get("이름")).toList());
        assertEquals(List.of(
                "3행 (A3) [이름]: 필수 값이 비어 있습니다.",
                "3행 (B3) [나이]: 정수 형식이 아닙니다: '1.5'",
                "3행 (C3) [가입일]: 날짜(yyyy-MM-dd) 형식이 아닙니다: '2024-02-30'",
                "3행 (D3) [이메일]: 형식이 올바르지 않습니다: 'no-at-sign'",
                "5행 (A5) [이름]: 최대 5자를 초과합니다 (7자).",
                "5행 (B5) [나이]: 정수 형식이 아닙니다: 'abc'"), messages(result));
    }

    @Test
    void errorListIsCappedButStillCounted() throws Exception {
        Path file = write(wb -> {
            Sheet s = wb.createSheet();
            row(s, 0, "이름", "나이", "가입일", "이메일");
            for (int i = 1; i <= 50; i++) {
                row(s, i, "a", "x", null, null);
            }
        });

        ValidationResult result = new StreamingXlsxValidator(memberSchema().maxErrors(10).build()).validate(file);

        assertEquals(50, result.errorCount());
        assertEquals(10, result.errors().size());
        assertTrue(result.errorsTruncated());
        assertFalse(result.aborted());
    }

    @Test
    void rowLimitAbortsReading() throws Exception {
        Path file = write(wb -> {
            Sheet s = wb.createSheet();
            row(s, 0, "이름", "나이", "가입일", "이메일");
            for (int i = 1; i <= 20; i++) {
                row(s, i, "a", "1", null, null);
            }
        });

        ValidationResult result = new StreamingXlsxValidator(memberSchema().maxDataRows(5).build()).validate(file);

        assertTrue(result.aborted());
        assertEquals(6, result.dataRows());
        assertEquals(List.of("7행: 데이터 행이 최대 5행을 초과합니다."), messages(result));
    }

    @Test
    void headerRowCanBeBelowATitleRow() throws Exception {
        Path file = write(wb -> {
            Sheet s = wb.createSheet();
            row(s, 0, "회원 업로드 양식");
            row(s, 1, "이름", "나이", "가입일", "이메일");
            row(s, 2, "a", "1", null, null);
        });

        ValidationResult result = new StreamingXlsxValidator(memberSchema().headerRowIndex(1).build()).validate(file);

        assertTrue(result.isValid(), () -> result.errors().toString());
        assertEquals(1, result.validRows());
    }

    @Test
    void emptySheetAndMissingHeaderRowAreReported() throws Exception {
        Path empty = write(wb -> wb.createSheet());
        ValidationResult r1 = new StreamingXlsxValidator(memberSchema().build()).validate(empty);
        assertFalse(r1.isValid());
        assertEquals(List.of("1행: 헤더 행을 찾을 수 없습니다 (빈 시트)."), messages(r1));

        Path noHeader = write(wb -> row(wb.createSheet(), 3, "a", "1"));
        ValidationResult r2 = new StreamingXlsxValidator(memberSchema().build()).validate(noHeader);
        assertFalse(r2.headerValid());
        assertEquals(List.of("1행: 헤더 행(1행)이 비어 있습니다."), messages(r2));
    }

    /**
     * Runs under -Xmx64m (see pom.xml). Loading this file with new XSSFWorkbook(...) needs several hundred MB.
     */
    @Test
    void largeFileIsStreamedWithinSmallHeap() throws Exception {
        int rowCount = 300_000;
        Path file = dir.resolve("large.xlsx");
        try (SXSSFWorkbook wb = new SXSSFWorkbook(100); OutputStream out = Files.newOutputStream(file)) {
            wb.setCompressTempFiles(true);
            Sheet s = wb.createSheet();
            row(s, 0, "이름", "나이", "가입일", "이메일");
            for (int i = 1; i <= rowCount; i++) {
                row(s, i, "u" + (i % 10_000), String.valueOf(i % 100), "2024-01-01",
                        i == 150_000 ? "broken" : "user" + i + "@example.com");
            }
            wb.write(out);
            wb.dispose();
        }

        AtomicLong consumed = new AtomicLong();
        AtomicLong maxBatch = new AtomicLong();
        ValidationResult result = new StreamingXlsxValidator(memberSchema().batchSize(500).build())
                .validate(file, batch -> {
                    consumed.addAndGet(batch.size());
                    maxBatch.accumulateAndGet(batch.size(), Math::max);
                });

        assertEquals(rowCount, result.dataRows());
        assertEquals(rowCount - 1, result.validRows());
        assertEquals(rowCount - 1, consumed.get());
        assertEquals(500, maxBatch.get());
        assertEquals(List.of("150001행 (D150001) [이메일]: 형식이 올바르지 않습니다: 'broken'"), messages(result));
    }

    @Test
    void inputStreamOverloadWorks() throws Exception {
        Path file = write(wb -> {
            Sheet s = wb.createSheet();
            row(s, 0, "이름", "나이", "가입일", "이메일");
            row(s, 1, "a", "1", null, null);
        });
        try (var in = Files.newInputStream(file)) {
            ValidationResult result = new StreamingXlsxValidator(memberSchema().build()).validate(in, null);
            assertTrue(result.isValid());
        }
    }

    private interface WorkbookFiller {
        void fill(Workbook wb) throws Exception;
    }

    private Path write(WorkbookFiller filler) throws Exception {
        Path file = Files.createTempFile(dir, "t", ".xlsx");
        try (XSSFWorkbook wb = new XSSFWorkbook(); OutputStream out = Files.newOutputStream(file)) {
            filler.fill(wb);
            wb.write(out);
        }
        return file;
    }

    private static void row(Sheet sheet, int index, String... values) {
        Row r = sheet.createRow(index);
        for (int i = 0; i < values.length; i++) {
            if (values[i] != null) {
                r.createCell(i).setCellValue(values[i]);
            }
        }
    }

    private static List<String> messages(ValidationResult result) {
        return result.errors().stream().map(ValidationError::toString).collect(Collectors.toList());
    }
}
