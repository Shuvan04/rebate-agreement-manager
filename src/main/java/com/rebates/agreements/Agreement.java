package com.rebates.agreements;

import java.time.LocalDate;
import java.util.List;

public record Agreement(long id, String name, Item customer, List<Item> products, LocalDate startDate,
                        LocalDate endDate, String rule, List<Level> levels, Status status) {
    /** A customer or a product. */
    public record Item(int id, String name) {}
}
