package com.rebates.report;

import com.rebates.agreements.Agreement;
import com.rebates.agreements.AgreementService;
import com.rebates.agreements.Status;
import com.rebates.rules.RebateRules;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/** Rebate owed on approved agreements, and the profit left once it is paid. */
@Service
@Transactional(readOnly = true)
public class RebateReport {
    public record AgreementLine(long id, String name, int customerId, String customer, String rule,
                                BigDecimal sales, BigDecimal rebate) {}

    public record CustomerLine(String customer, BigDecimal sales, BigDecimal profit, BigDecimal rebate) {
        public BigDecimal getProfitLeft() { return profit.subtract(rebate); }

        public BigDecimal getMarginPercent() { return percentOfSales(profit); }

        public BigDecimal getMarginLeftPercent() { return percentOfSales(getProfitLeft()); }

        /** Null when there are no sales to compare with. */
        private BigDecimal percentOfSales(BigDecimal amount) {
            return sales.signum() == 0 ? null : amount.multiply(new BigDecimal(100)).divide(sales, 2, RoundingMode.HALF_UP);
        }
    }

    public record Report(CustomerLine total, List<CustomerLine> customers, List<AgreementLine> agreements) {}

    private record CustomerSales(int id, String name, BigDecimal sales, BigDecimal profit) {}

    private final JdbcClient db;
    private final AgreementService agreements;
    private final RebateRules rules;

    public RebateReport(JdbcClient db, AgreementService agreements, RebateRules rules) {
        this.db = db;
        this.agreements = agreements;
        this.rules = rules;
    }

    public Report build() {
        List<AgreementLine> owed = agreements.all().stream().filter(a -> a.status() == Status.APPROVED).map(a -> {
            BigDecimal sales = coveredSales(a.id());
            return new AgreementLine(a.id(), a.name(), a.customer().id(), a.customer().name(), a.rule(), sales,
                    rules.rebate(a.rule(), sales, a.levels()));
        }).toList();
        List<CustomerLine> customers = db.sql("""
                SELECT c.id, c.name, SUM(s.quantity * s.unit_price) AS sales,
                       SUM(s.quantity * (s.unit_price - s.unit_cost)) AS profit
                FROM sales s JOIN customers c ON c.id = s.customer_id
                GROUP BY c.id, c.name ORDER BY sales DESC, c.name""").query(CustomerSales.class).list().stream()
                .map(c -> new CustomerLine(c.name(), c.sales(), c.profit(), owed.stream()
                        .filter(line -> line.customerId() == c.id()).map(AgreementLine::rebate)
                        .reduce(new BigDecimal("0.00"), BigDecimal::add))).toList();
        CustomerLine total = customers.stream().reduce(
                new CustomerLine("All customers", BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO),
                (a, b) -> new CustomerLine(a.customer(), a.sales().add(b.sales()), a.profit().add(b.profit()), a.rebate().add(b.rebate())));
        return new Report(total, customers, owed);
    }

    /** What this customer bought of the agreement's products between its dates, both days included. */
    public BigDecimal coveredSales(long agreementId) {
        return db.sql("""
                SELECT COALESCE(SUM(s.quantity * s.unit_price), 0) FROM agreements a
                JOIN agreement_products ap ON ap.agreement_id = a.id
                JOIN sales s ON s.customer_id = a.customer_id AND s.product_id = ap.product_id
                  AND s.sold_on BETWEEN a.start_date AND a.end_date
                WHERE a.id = ?""").param(agreementId).query(BigDecimal.class).single();
    }
}
