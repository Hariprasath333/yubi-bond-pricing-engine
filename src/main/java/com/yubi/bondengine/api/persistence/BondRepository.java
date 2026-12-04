package com.yubi.bondengine.api.persistence;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yubi.bondengine.api.dto.BondTermsDto;
import com.yubi.bondengine.api.dto.PricingDtos.AuditEntry;
import com.yubi.bondengine.core.pricing.PricingResult;
import com.yubi.bondengine.core.pricing.Quote;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

/**
 * Bond master persistence with plain JDBC: explicit, reviewable SQL and no ORM magic on the hot path.
 * Key columns are denormalised for indexed queries; the full term sheet is kept as JSON.
 */
@Repository
public class BondRepository {

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public BondRepository(JdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    /** Inserts a bond; a duplicate id raises Spring's DuplicateKeyException (mapped to HTTP 409). */
    public void insert(BondTermsDto terms) {
        jdbc.update("""
                        INSERT INTO bond (id, issue_date, maturity_date, coupon_rate, frequency, day_count, terms_json)
                        VALUES (?, ?, ?, ?, ?, ?, ?)""",
                terms.id(), terms.issueDate(), terms.maturityDate(), BigDecimal.valueOf(terms.couponRate()),
                terms.frequency(), terms.dayCount().name(), toJson(terms));
    }

    public Optional<BondTermsDto> findById(String id) {
        List<String> rows = jdbc.queryForList("SELECT terms_json FROM bond WHERE id = ?", String.class, id);
        return rows.stream().findFirst().map(this::fromJson);
    }

    public List<BondTermsDto> findMaturingBefore(LocalDate date, int limit) {
        return jdbc.queryForList(
                        "SELECT terms_json FROM bond WHERE maturity_date < ? ORDER BY maturity_date, id LIMIT ?",
                        String.class, date, limit)
                .stream().map(this::fromJson).toList();
    }

    public void audit(String bondId, Quote quote, PricingResult r) {
        jdbc.update("""
                        INSERT INTO price_audit (bond_id, settlement_date, quote_type, quote_value, clean_price, ytm)
                        VALUES (?, ?, ?, ?, ?, ?)""",
                bondId, r.settlementDate(), quote.type().name(), quote.value(), r.cleanPrice(), r.yieldToMaturity());
    }

    public List<AuditEntry> auditTrail(String bondId, int limit) {
        return jdbc.query("""
                        SELECT id, bond_id, settlement_date, quote_type, quote_value, clean_price, ytm, priced_at
                        FROM price_audit WHERE bond_id = ? ORDER BY priced_at DESC, id DESC LIMIT ?""",
                (rs, i) -> new AuditEntry(
                        rs.getLong("id"),
                        rs.getString("bond_id"),
                        rs.getObject("settlement_date", LocalDate.class),
                        rs.getString("quote_type"),
                        rs.getDouble("quote_value"),
                        rs.getDouble("clean_price"),
                        rs.getDouble("ytm"),
                        rs.getObject("priced_at", OffsetDateTime.class)),
                bondId, limit);
    }

    private String toJson(BondTermsDto terms) {
        try {
            return mapper.writeValueAsString(terms);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("cannot serialise bond " + terms.id(), e);
        }
    }

    private BondTermsDto fromJson(String json) {
        try {
            return mapper.readValue(json, BondTermsDto.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("corrupt bond record", e);
        }
    }
}
