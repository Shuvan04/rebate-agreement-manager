package com.rebates.web;

import com.rebates.Problem;
import com.rebates.agreements.Agreement;
import com.rebates.agreements.AgreementRequest;
import com.rebates.agreements.Level;
import org.springframework.util.MultiValueMap;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

/** The agreement form as typed, so it can be shown again with nothing lost when something is wrong. */
public record AgreementForm(String name, String customerId, List<String> productIds, String startDate,
                            String endDate, String rule, List<Row> levels) {
    public record Row(String from, String percent) {}

    static AgreementForm empty() {
        String year = String.valueOf(LocalDate.now().getYear());
        return new AgreementForm("", "", List.of(), year + "-01-01", year + "-12-31", "", List.of(new Row("0", "0")));
    }

    static AgreementForm of(Agreement a) {
        return new AgreementForm(a.name(), String.valueOf(a.customer().id()),
                a.products().stream().map(p -> String.valueOf(p.id())).toList(), a.startDate().toString(),
                a.endDate().toString(), a.rule(), a.levels().stream().map(l -> new Row(plain(l.from()), plain(l.percent()))).toList());
    }

    static AgreementForm of(MultiValueMap<String, String> sent) {
        List<String> from = sent.getOrDefault("levelFrom", List.of());
        List<String> percent = sent.getOrDefault("levelPercent", List.of());
        List<Row> rows = new ArrayList<>();
        for (int i = 0; i < Math.min(from.size(), percent.size()); i++) {
            if (!from.get(i).isBlank() || !percent.get(i).isBlank()) rows.add(new Row(from.get(i), percent.get(i)));
        }
        return new AgreementForm(sent.getFirst("name"), sent.getFirst("customerId"),
                sent.getOrDefault("productIds", List.of()), sent.getFirst("startDate"), sent.getFirst("endDate"),
                sent.getFirst("rule"), rows);
    }

    AgreementRequest toRequest() {
        return new AgreementRequest(name, id(customerId), productIds.stream().map(AgreementForm::id).toList(),
                date(startDate), date(endDate), rule == null || rule.isBlank() ? null : rule,
                levels.stream().map(r -> new Level(number(r.from()), number(r.percent()))).toList());
    }

    private static Integer id(String text) {
        return text == null || !text.matches("\\d{1,9}") ? null : Integer.valueOf(text);
    }

    private static LocalDate date(String text) {
        try {
            return text == null || text.isBlank() ? null : LocalDate.parse(text);
        } catch (DateTimeParseException e) {
            throw Problem.invalid("Enter dates like 2026-12-31");
        }
    }

    static BigDecimal number(String text) {
        if (text == null || text.isBlank()) return null;
        String digits = text.strip().replace(",", "");
        if (!digits.matches("-?\\d{1,20}(\\.\\d{1,10})?")) throw Problem.invalid("\"" + text + "\" is not a number");
        return new BigDecimal(digits);
    }

    private static String plain(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString();
    }
}
