package com.rebates.agreements;

import java.math.BigDecimal;

/** Sales above {@code from} earn {@code percent}. How they earn it depends on the rule. */
public record Level(BigDecimal from, BigDecimal percent) {}
