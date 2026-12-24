package com.rebates.web;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Text formatting for the pages, used there as @fmt.money and so on. */
@Component("fmt")
public class Format {
    /** The firm's own time zone. Hosts usually run on UTC, which is 5 hours 30 minutes behind it. */
    static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.ENGLISH).withZone(INDIA);

    public String time(Instant moment) {
        return TIME.format(moment);
    }

    /** Indian grouping, for example ₹12,34,567.50. Java's own en_IN format groups by thousands only. */
    public String money(BigDecimal amount) {
        if (amount == null) return "–";
        String[] parts = amount.abs().setScale(2, RoundingMode.HALF_UP).toPlainString().split("\\.");
        return (amount.signum() < 0 ? "−₹" : "₹") + group(parts[0]) + "." + parts[1];
    }

    /** For amounts people can edit: grouped like money, without the symbol or a pointless .00. */
    public static String amount(BigDecimal value) {
        String[] parts = value.toPlainString().split("\\.");
        boolean whole = parts.length == 1 || parts[1].matches("0*");
        return group(parts[0]) + (whole ? "" : "." + parts[1]);
    }

    public String percent(BigDecimal value) {
        if (value == null) return "–";
        String digits = value.abs().stripTrailingZeros().toPlainString();
        return (value.signum() < 0 ? "−" : "") + digits + "%";
    }

    private static String group(String digits) {
        if (digits.length() <= 3) return digits;
        int split = digits.length() - 3;
        return digits.substring(0, split).replaceAll("(?<=\\d)(?=(\\d\\d)+$)", ",") + "," + digits.substring(split);
    }
}
