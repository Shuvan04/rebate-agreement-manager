package com.rebates.sales;

import com.rebates.Problem;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

/** Loads sales from CSV text. Good rows are stored, and every bad row is listed with the reason. */
@Service
public class SalesImport {
    public record BadRow(long line, String row, String reason) {}

    public record Result(int imported, int alreadyStored, List<BadRow> badRows) {}

    private record Product(int id, BigDecimal costPrice) {}

    private static final List<String> COLUMNS = List.of("sale_ref", "sold_on", "product", "customer", "quantity", "unit_price");

    private final JdbcClient db;

    public SalesImport(JdbcClient db) {
        this.db = db;
    }

    @Transactional
    public Result run(String csv) {
        int imported = 0;
        int alreadyStored = 0;
        List<BadRow> badRows = new ArrayList<>();
        // Excel starts UTF-8 files with a byte order mark, which would hide the first column name.
        String text = csv.startsWith("\uFEFF") ? csv.substring(1) : csv;
        CSVFormat format = CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).setTrim(true).get();
        try (CSVParser parser = format.parse(new StringReader(text))) {
            List<String> missing = COLUMNS.stream().filter(c -> !parser.getHeaderMap().containsKey(c)).toList();
            if (!missing.isEmpty()) throw Problem.invalid("The file is missing these columns: " + String.join(", ", missing));
            for (CSVRecord row : parser) {
                try {
                    if (store(row)) imported++;
                    else alreadyStored++;
                } catch (BadValue e) {
                    badRows.add(new BadRow(parser.getCurrentLineNumber(), String.join(", ", row.toList()), e.getMessage()));
                }
            }
        } catch (IOException | UncheckedIOException | IllegalArgumentException e) {
            // Thrown inside a transaction, so nothing from an unreadable file is kept.
            throw Problem.invalid("This is not a valid CSV file. Check its quotes and column names.");
        }
        return new Result(imported, alreadyStored, badRows);
    }

    /** Returns false when the sale is already stored. */
    private boolean store(CSVRecord row) {
        if (!row.isConsistent()) throw new BadValue("Has " + row.size() + " columns instead of " + row.getParser().getHeaderMap().size());
        String ref = text(row, "sale_ref");
        if (ref.length() > 50) throw new BadValue("sale_ref is longer than 50 characters");
        LocalDate soldOn = date(text(row, "sold_on"));
        int quantity = quantity(text(row, "quantity"));
        BigDecimal unitPrice = price(text(row, "unit_price"));
        String productName = text(row, "product");
        Product product = db.sql("SELECT id, cost_price FROM products WHERE name = ?").param(productName)
                .query(Product.class).optional().orElseThrow(() -> new BadValue("Unknown product " + productName));
        String customerName = text(row, "customer");
        int customer = db.sql("SELECT id FROM customers WHERE name = ?").param(customerName)
                .query(Integer.class).optional().orElseThrow(() -> new BadValue("Unknown customer " + customerName));
        // The cost is copied, so a later price change does not rewrite old profits.
        try {
            db.sql("""
                INSERT INTO sales (sale_ref, sold_on, product_id, customer_id, quantity, unit_price, unit_cost)
                VALUES (?, ?, ?, ?, ?, ?, ?)""")
                .params(ref, soldOn, product.id(), customer, quantity, unitPrice, product.costPrice()).update();
            return true;
        } catch (DuplicateKeyException e) {
            return false;
        }
    }

    private static String text(CSVRecord row, String column) {
        String value = row.get(column);
        if (value.isBlank()) throw new BadValue(column + " is missing");
        return value.strip();
    }

    private static LocalDate date(String text) {
        try {
            LocalDate date = LocalDate.parse(text);
            if (date.getYear() >= 2000 && date.getYear() <= 2100) return date;
        } catch (DateTimeParseException e) {
            // Reported below with the same message.
        }
        throw new BadValue("sold_on must be a date like 2026-12-31, not " + text);
    }

    private static int quantity(String text) {
        try {
            int quantity = Integer.parseInt(text);
            if (quantity > 0) return quantity;
        } catch (NumberFormatException e) {
            // Reported below with the same message.
        }
        throw new BadValue("quantity must be a whole number above 0, not " + text);
    }

    private static BigDecimal price(String text) {
        if (text.matches("\\d{1,10}(\\.\\d{1,2})?")) return new BigDecimal(text);
        throw new BadValue("unit_price must be a number, 0 or more, with at most 2 decimals, not " + text);
    }

    private static class BadValue extends RuntimeException {
        BadValue(String message) {
            super(message);
        }
    }
}
