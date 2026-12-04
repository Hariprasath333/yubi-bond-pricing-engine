package com.yubi.bondengine.api;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.hamcrest.Matchers.closeTo;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end HTTP tests: real Spring context, real H2 schema, real pricing engine. Only the servlet
 * container is mocked (MockMvc). Each test uses its own bond ids because the in-memory database is
 * shared by every test in the context.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ApiIntegrationTest {

    /** Same bond as ExcelParityTest.excelPrice: Excel PRICE(2008-02-15, 2017-11-15, 5.75%, 6.5%, 100, 2, 0). */
    private static String excelBond(String id) {
        return """
                {"id":"%s","issueDate":"2007-11-15","maturityDate":"2017-11-15","couponRate":0.0575,
                 "frequency":2,"dayCount":"THIRTY_360_US","paymentConvention":"UNADJUSTED","endOfMonth":false,
                 "yieldConvention":"SIMPLE_IN_FINAL_PERIOD"}""".formatted(id);
    }

    private static String priceRequest(String bondJson, String settlement, String quoteType, double value) {
        return """
                {"bond":%s,"settlementDate":"%s","quote":{"type":"%s","value":%s}}"""
                .formatted(bondJson, settlement, quoteType, value);
    }

    private static final String EXCEL_PRICE_REQUEST =
            priceRequest(excelBond("EXCEL-1"), "2008-02-15", "YIELD", 0.065);

    @Autowired
    private MockMvc mvc;

    private ResultActions postJson(String url, String body) throws Exception {
        return mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    @DisplayName("POST /price reproduces Excel PRICE() = 94.63436162 through the HTTP layer")
    void excelParityOverHttp() throws Exception {
        postJson("/api/v1/price", EXCEL_PRICE_REQUEST)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bondId").value("EXCEL-1"))
                .andExpect(jsonPath("$.cleanPrice", closeTo(94.63436162, 5e-9), Double.class))
                .andExpect(jsonPath("$.yieldToMaturity", closeTo(0.065, 1e-15), Double.class))
                .andExpect(jsonPath("$.accruedInterest", closeTo(1.4375, 1e-12), Double.class)); // 90/360 * 5.75
    }

    @Test
    @DisplayName("Bean-validation failure (coupon > 100%) is a 400 problem+json")
    void beanValidationIs400() throws Exception {
        String bad = EXCEL_PRICE_REQUEST.replace("\"couponRate\":0.0575", "\"couponRate\":1.5");
        postJson("/api/v1/price", bad)
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    @DisplayName("Domain-validation failure (frequency 3, maturity before issue) is a 400 with the reason")
    void domainValidationIs400() throws Exception {
        postJson("/api/v1/price", EXCEL_PRICE_REQUEST.replace("\"frequency\":2", "\"frequency\":3"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid input"))
                .andExpect(jsonPath("$.detail", containsString("unsupported frequency")));

        postJson("/api/v1/price", EXCEL_PRICE_REQUEST.replace("\"maturityDate\":\"2017-11-15\"",
                "\"maturityDate\":\"2006-11-15\""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("maturityDate must be after issueDate")));
    }

    @Test
    @DisplayName("Malformed JSON is a 400, not a 500")
    void malformedJsonIs400() throws Exception {
        postJson("/api/v1/price", "{\"bond\": ")
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("A price no admissible yield can reach is a 422, not a wrong number")
    void unattainablePriceIs422() throws Exception {
        String bond = """
                {"id":"UNREACHABLE","issueDate":"2020-01-15","maturityDate":"2030-01-15","couponRate":0.07,
                 "frequency":2,"dayCount":"ACT_ACT_ICMA","paymentConvention":"UNADJUSTED","endOfMonth":false}""";
        postJson("/api/v1/price", priceRequest(bond, "2030-01-14", "CLEAN_PRICE", 1000))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.title").value("Cannot price"))
                .andExpect(jsonPath("$.detail", containsString("could not bracket")));
    }

    @Test
    @DisplayName("Batch: one bad item is reported in place; the others still price, order preserved")
    void batchWithOneBadItem() throws Exception {
        String good1 = priceRequest(excelBond("B-1"), "2008-02-15", "YIELD", 0.065);
        String bad = priceRequest(excelBond("B-BAD").replace("\"maturityDate\":\"2017-11-15\"",
                "\"maturityDate\":\"2006-11-15\""), "2008-02-15", "YIELD", 0.065);
        String good2 = priceRequest(excelBond("B-3"), "2008-02-15", "CLEAN_PRICE", 94.63436162);
        postJson("/api/v1/price/batch", "{\"requests\":[" + good1 + "," + bad + "," + good2 + "]}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(3))
                .andExpect(jsonPath("$.succeeded").value(2))
                .andExpect(jsonPath("$.failed").value(1))
                .andExpect(jsonPath("$.results", hasSize(3)))
                .andExpect(jsonPath("$.results[0].bondId").value("B-1"))
                .andExpect(jsonPath("$.results[0].result.cleanPrice", closeTo(94.63436162, 5e-9), Double.class))
                .andExpect(jsonPath("$.results[1].index").value(1))
                .andExpect(jsonPath("$.results[1].bondId").value("B-BAD"))
                .andExpect(jsonPath("$.results[1].result").value(nullValue()))
                .andExpect(jsonPath("$.results[1].error", containsString("maturityDate")))
                .andExpect(jsonPath("$.results[2].bondId").value("B-3"))
                .andExpect(jsonPath("$.results[2].error").value(nullValue()))
                .andExpect(jsonPath("$.results[2].result.yieldToMaturity", closeTo(0.065, 1e-9), Double.class));
    }

    @Test
    @DisplayName("Register bond -> price stored bond -> audit trail records the call")
    void registerPriceAndAudit() throws Exception {
        postJson("/api/v1/bonds", excelBond("STORED-1"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/v1/bonds/STORED-1"))
                .andExpect(jsonPath("$.id").value("STORED-1"));

        mvc.perform(get("/api/v1/bonds/STORED-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.couponRate").value(0.0575))
                .andExpect(jsonPath("$.dayCount").value("THIRTY_360_US"));

        postJson("/api/v1/bonds/STORED-1/price",
                "{\"settlementDate\":\"2008-02-15\",\"quote\":{\"type\":\"YIELD\",\"value\":0.065}}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cleanPrice", closeTo(94.63436162, 5e-9), Double.class));

        mvc.perform(get("/api/v1/bonds/STORED-1/audit"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].bondId").value("STORED-1"))
                .andExpect(jsonPath("$[0].settlementDate").value("2008-02-15"))
                .andExpect(jsonPath("$[0].quoteType").value("YIELD"))
                .andExpect(jsonPath("$[0].cleanPrice", closeTo(94.63436162, 5e-9), Double.class))
                .andExpect(jsonPath("$[0].pricedAt", notNullValue()));
    }

    @Test
    @DisplayName("Registering the same bond id twice is a 409")
    void duplicateIdIs409() throws Exception {
        postJson("/api/v1/bonds", excelBond("DUP-1")).andExpect(status().isCreated());
        postJson("/api/v1/bonds", excelBond("DUP-1"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Duplicate"));
    }

    @Test
    @DisplayName("Unknown bond id is a 404 for read, price and audit")
    void unknownIdIs404() throws Exception {
        mvc.perform(get("/api/v1/bonds/NO-SUCH-BOND"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail", containsString("NO-SUCH-BOND")));
        postJson("/api/v1/bonds/NO-SUCH-BOND/price",
                "{\"settlementDate\":\"2008-02-15\",\"quote\":{\"type\":\"YIELD\",\"value\":0.065}}")
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/bonds/NO-SUCH-BOND/audit"))
                .andExpect(status().isNotFound());
    }
}
