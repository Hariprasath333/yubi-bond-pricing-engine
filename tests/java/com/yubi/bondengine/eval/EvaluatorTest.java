package com.yubi.bondengine.eval;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EvaluatorTest {

    @Test
    @DisplayName("End-to-end evaluation on the sample data passes and reports invalid rows")
    void endToEnd() throws Exception {
        Path out = Files.createTempDirectory("eval");
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        int code = new Evaluator(new PrintStream(buf, true, StandardCharsets.UTF_8))
                .run(new String[]{"evaluate", "--out", out.toString(), "--n", "3000", "--threads", "4"});
        String log = buf.toString(StandardCharsets.UTF_8);
        assertEquals(0, code, log);
        assertTrue(log.contains("RESULT: PASS"), log);
        List<String> rows = Files.readAllLines(out.resolve("results.csv"));
        assertTrue(rows.stream().anyMatch(r -> r.startsWith("EXCEL-PRICE-PARITY,OK,YIELD,94.6343616")), String.join("\n", rows));
        assertTrue(rows.stream().anyMatch(r -> r.contains(",INVALID,")), "invalid row must be reported");
        assertTrue(rows.stream().anyMatch(r -> r.startsWith("SAMPLE-INVALID-SETTLEMENT,ERROR")));
        assertTrue(Files.readString(out.resolve("benchmark.json")).contains("\"determinismMismatches\": 0"));
    }

    @Test
    @DisplayName("CSV list fields parse step-ups and amortization")
    void listFields() {
        assertEquals(2, CsvLoader.parseSteps("2027-01-01:0.08|2028-01-01:0.09").size());
        assertEquals(1, CsvLoader.parseAmortization("2027-01-15:20").size());
        assertEquals(0, CsvLoader.parseSteps("").size());
    }
}
