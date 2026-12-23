package com.rebates.agreements;

import com.rebates.Problem;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/** What someone enters to create or change an agreement. */
public record AgreementRequest(String name, Integer customerId, List<Integer> productIds, LocalDate startDate,
                               LocalDate endDate, String rule, List<Level> levels) {
    private static final BigDecimal MAX_AMOUNT = new BigDecimal("99999999999999.99");

    /** Returns a tidy copy, with levels in order, or explains the first thing that is wrong. */
    AgreementRequest checked() {
        check(name != null && !name.isBlank(), "Give the agreement a name");
        check(name.strip().length() <= 100, "The name can have at most 100 characters");
        check(customerId != null, "Choose a customer");
        check(productIds != null && !productIds.isEmpty() && productIds.stream().allMatch(Objects::nonNull),
                "Choose at least one product");
        check(startDate != null && endDate != null, "Enter a start date and an end date");
        check(!endDate.isBefore(startDate), "The end date is before the start date");
        check(startDate.getYear() >= 2000 && endDate.getYear() <= 2100, "Use dates between 2000 and 2100");
        check(rule != null, "Choose a rebate type");
        check(levels != null && !levels.isEmpty(), "Add at least one rebate level");
        check(levels.size() <= 20, "Use at most 20 rebate levels");
        for (Level level : levels) {
            check(level != null && level.from() != null && level.percent() != null,
                    "Every level needs an amount and a percentage");
            check(level.from().signum() >= 0 && level.from().compareTo(MAX_AMOUNT) <= 0 && twoDecimals(level.from()),
                    "Level amounts must be 0 or more, with at most 2 decimals");
            check(level.percent().signum() >= 0 && level.percent().compareTo(new BigDecimal(100)) <= 0
                    && twoDecimals(level.percent()), "Percentages must be from 0 to 100, with at most 2 decimals");
        }
        List<Level> sorted = levels.stream().sorted(Comparator.comparing(Level::from)).toList();
        for (int i = 1; i < sorted.size(); i++) {
            check(sorted.get(i).from().compareTo(sorted.get(i - 1).from()) != 0, "Two levels start at the same amount");
        }
        return new AgreementRequest(name.strip(), customerId, productIds.stream().distinct().toList(),
                startDate, endDate, rule, sorted);
    }

    private static boolean twoDecimals(BigDecimal value) {
        return value.stripTrailingZeros().scale() <= 2;
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw Problem.invalid(message);
    }
}
