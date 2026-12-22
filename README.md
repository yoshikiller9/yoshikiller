# yoshikiller

대용량 `.xlsx` 업로드 파일의 **헤더와 데이터를 메모리 부족(OOM) 없이 검사**하는 Java 모듈입니다.

## 왜 OOM이 나는가

```java
Workbook wb = new XSSFWorkbook(file.getInputStream()); // 전체 파일을 객체 트리로 적재
```

`XSSFWorkbook`은 모든 셀을 객체로 만들기 때문에 압축된 파일 크기의 수십~수백 배 힙을 씁니다.
12MB / 50만 행 파일은 `-Xmx1g`에서도 `OutOfMemoryError`가 발생합니다.

`StreamingXlsxValidator`는 POI의 SAX 이벤트 API(`XSSFReader` + `XSSFSheetXMLHandler`)로 **한 행씩** 읽으면서
검사하고, 통과한 행만 배치 단위로 넘겨줍니다. 같은 파일을 `-Xmx64m`에서 약 5초에 처리합니다.

## 사용법

```java
ExcelSchema schema = ExcelSchema.builder()
        .column(ColumnRule.of("이름").required().maxLength(50))
        .column(ColumnRule.of("나이").type(ColumnType.INTEGER).required())
        .column(ColumnRule.of("가입일").type(ColumnType.DATE))
        .column(ColumnRule.of("이메일").pattern("[^@\\s]+@[^@\\s]+"))
        .headerRowIndex(0)          // 헤더 위치 (0부터). 제목 행이 있으면 1
        .allowUnknownColumns(false) // 정의되지 않은 헤더가 있으면 오류
        .maxDataRows(1_000_000)     // 초과 시 즉시 중단
        .maxErrors(1_000)           // 오류는 이 개수까지만 보관 (총 개수는 계속 셈)
        .batchSize(1_000)
        .build();

ValidationResult result = new StreamingXlsxValidator(schema)
        .validate(path, rows -> memberRepository.batchInsert(rows)); // rows: List<Map<헤더, 값>>

if (!result.isValid()) {
    result.errors().forEach(e -> log.warn(e.toString())); // 예: "3행 (B3) [나이]: 정수 형식이 아닙니다: '1.5'"
}
```

### Spring `MultipartFile`

`OPCPackage.open(InputStream)`은 파일 전체를 메모리에 올리므로, 업로드 파일을 **디스크에 둔 채** 경로로 넘기세요.

```java
@PostMapping("/members/upload")
public ValidationResult upload(@RequestParam MultipartFile file) throws IOException {
    Path tmp = Files.createTempFile("upload-", ".xlsx");
    try {
        file.transferTo(tmp);
        return new StreamingXlsxValidator(SCHEMA).validate(tmp, memberService::insertBatch);
    } finally {
        Files.deleteIfExists(tmp);
    }
}
```

```properties
spring.servlet.multipart.max-file-size=50MB
spring.servlet.multipart.max-request-size=50MB
spring.servlet.multipart.file-size-threshold=0   # 메모리 대신 디스크에 저장
```

`validate(InputStream, consumer)` 오버로드도 있지만 내부적으로 임시 파일에 복사한 뒤 같은 방식으로 처리합니다.

## 검사 항목

| 구분 | 내용 |
| --- | --- |
| 헤더 | 필수 헤더 누락, 중복 헤더, 알 수 없는 헤더, 헤더 행 비어 있음. 헤더가 틀리면 데이터는 읽지 않고 중단 |
| 데이터 | 필수 값, 타입(`STRING`/`INTEGER`/`DECIMAL`/`DATE`), 최대 길이, 정규식 |
| 기타 | 빈 행은 건너뜀, 최대 행 수 초과 시 중단, 열 순서 무관 |

값은 정규화되어 전달됩니다: 앞뒤 공백 제거, 숫자는 표시 서식(`1,234`) 없이 `1234`,
날짜 셀은 서식(`yyyy"년" m"월" d"일"` 등)과 관계없이 `yyyy-MM-dd`. 텍스트로 입력된 날짜는
`yyyy-MM-dd`, `yyyy/MM/dd`, `yyyy.MM.dd`, `yyyyMMdd`를 허용합니다.

## 주의할 점

- **전부 성공해야 저장(all-or-nothing)** 이라면 트랜잭션 안에서 배치 insert 후 `!result.isValid()`이면 롤백하거나,
  `validate(path)`로 먼저 검사만 하고 통과 시 한 번 더 읽어 저장하세요(2-pass). 오류 행을 모아 두는 방식은 다시 OOM을 부릅니다.
- 첫 번째 시트만 검사합니다.
- 공유 문자열 테이블(sharedStrings.xml)은 메모리에 올라갑니다. 메모리 사용량은 **행 수가 아니라 고유 문자열 수**에
  비례하며, 고유 문자열 약 50만 개 파일은 64MB 힙으로 충분했습니다. 그보다 훨씬 큰 파일이라면
  [excel-streaming-reader](https://github.com/pjfanning/excel-streaming-reader)의 임시 파일 기반 shared strings를 고려하세요.
- 압축 폭탄(zip bomb) 방어는 POI 기본값(`ZipSecureFile`)을 그대로 사용합니다.

## 빌드 / 테스트

```bash
mvn test   # 테스트 JVM은 -Xmx64m으로 실행되며, 30만 행 파일 스트리밍 테스트를 포함합니다.
```
