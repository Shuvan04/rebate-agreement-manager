package com.rebates.agreements;

import com.rebates.Problem;
import com.rebates.agreements.Agreement.Item;
import com.rebates.agreements.Status.Action;
import com.rebates.rules.RebateRules;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

@Service
@Transactional
public class AgreementService {
    public record Change(Status status, String note, Instant changedAt) {}

    private final JdbcClient db;
    private final RebateRules rules;

    public AgreementService(JdbcClient db, RebateRules rules) {
        this.db = db;
        this.rules = rules;
    }

    @Transactional(readOnly = true)
    public List<Agreement> all() {
        return db.sql("SELECT id FROM agreements ORDER BY id DESC").query(Long.class).list().stream().map(this::find).toList();
    }

    @Transactional(readOnly = true)
    public Agreement find(long id) {
        List<Item> products = db.sql("""
                SELECT p.id, p.name FROM agreement_products ap JOIN products p ON p.id = ap.product_id
                WHERE ap.agreement_id = ? ORDER BY p.name""").param(id).query(Item.class).list();
        List<Level> levels = db.sql("""
                SELECT from_amount, percent FROM rebate_levels WHERE agreement_id = ? ORDER BY from_amount""")
                .param(id).query((rs, n) -> new Level(rs.getBigDecimal(1), rs.getBigDecimal(2))).list();
        return db.sql("""
                SELECT a.*, c.name AS customer FROM agreements a JOIN customers c ON c.id = a.customer_id
                WHERE a.id = ?""").param(id)
                .query((rs, n) -> new Agreement(id, rs.getString("name"),
                        new Item(rs.getInt("customer_id"), rs.getString("customer")), products,
                        rs.getObject("start_date", LocalDate.class), rs.getObject("end_date", LocalDate.class),
                        rs.getString("rule_name"), levels, Status.valueOf(rs.getString("status"))))
                .optional().orElseThrow(() -> Problem.notFound("There is no agreement with number " + id));
    }

    @Transactional(readOnly = true)
    public List<Change> history(long id) {
        // Counted in seconds, so the time zones of the database and this computer cannot shift it.
        return db.sql("SELECT status, note, UNIX_TIMESTAMP(changed_at) FROM agreement_history WHERE agreement_id = ? ORDER BY id")
                .param(id).query((rs, n) -> new Change(Status.valueOf(rs.getString(1)), rs.getString(2),
                        Instant.ofEpochSecond(rs.getLong(3)))).list();
    }

    @Transactional(readOnly = true)
    public List<Item> customers() {
        return db.sql("SELECT id, name FROM customers ORDER BY name").query(Item.class).list();
    }

    @Transactional(readOnly = true)
    public List<Item> products() {
        return db.sql("SELECT id, name FROM products ORDER BY name").query(Item.class).list();
    }

    public Agreement create(AgreementRequest request) {
        AgreementRequest r = check(request);
        GeneratedKeyHolder key = new GeneratedKeyHolder();
        db.sql("INSERT INTO agreements (name, customer_id, start_date, end_date, rule_name) VALUES (?, ?, ?, ?, ?)")
                .params(r.name(), r.customerId(), r.startDate(), r.endDate(), r.rule()).update(key);
        long id = key.getKey().longValue();
        saveDetails(id, r);
        record(id, Status.DRAFT, null);
        return find(id);
    }

    public Agreement update(long id, AgreementRequest request) {
        if (lock(id) != Status.DRAFT) throw Problem.conflict("Only a draft can be changed");
        AgreementRequest r = check(request);
        db.sql("UPDATE agreements SET name = ?, customer_id = ?, start_date = ?, end_date = ?, rule_name = ? WHERE id = ?")
                .params(r.name(), r.customerId(), r.startDate(), r.endDate(), r.rule(), id).update();
        db.sql("DELETE FROM agreement_products WHERE agreement_id = ?").param(id).update();
        db.sql("DELETE FROM rebate_levels WHERE agreement_id = ?").param(id).update();
        saveDetails(id, r);
        return find(id);
    }

    /** Submits, approves, rejects or reopens an agreement. */
    public Agreement move(long id, Action action, String note) {
        Status now = lock(id);
        if (now != action.from) {
            throw Problem.conflict("This agreement is " + now.name().toLowerCase() + ", and only one that is "
                    + action.from.name().toLowerCase() + " can become " + action.to.name().toLowerCase());
        }
        String reason = note == null || note.isBlank() ? null : note.strip();
        if (action == Action.REJECT && reason == null) throw Problem.invalid("Say why you are rejecting it");
        if (reason != null && reason.length() > 500) throw Problem.invalid("The note can have at most 500 characters");
        if (action == Action.APPROVE) refuseOverlap(id);
        db.sql("UPDATE agreements SET status = ? WHERE id = ?").params(action.to.name(), id).update();
        record(id, action.to, reason);
        return find(id);
    }

    /** Two approved agreements must never pay a rebate on the same sale. */
    private void refuseOverlap(long id) {
        db.sql("""
                SELECT other.name FROM agreements mine
                JOIN agreements other ON other.customer_id = mine.customer_id AND other.id <> mine.id
                  AND other.status = 'APPROVED'
                  AND other.start_date <= mine.end_date AND other.end_date >= mine.start_date
                JOIN agreement_products a ON a.agreement_id = mine.id
                JOIN agreement_products b ON b.agreement_id = other.id AND b.product_id = a.product_id
                WHERE mine.id = ? LIMIT 1""").param(id).query(String.class).optional().ifPresent(name -> {
            throw Problem.conflict("The approved agreement \"" + name + "\" already covers one of these products in this period");
        });
    }

    /** Also locks the customer, so two of their agreements cannot be approved at the same moment. */
    private Status lock(long id) {
        return db.sql("""
                SELECT a.status FROM agreements a JOIN customers c ON c.id = a.customer_id
                WHERE a.id = ? FOR UPDATE""").param(id).query(String.class).optional().map(Status::valueOf)
                .orElseThrow(() -> Problem.notFound("There is no agreement with number " + id));
    }

    private AgreementRequest check(AgreementRequest request) {
        AgreementRequest r = request.checked();
        rules.describe(r.rule());
        if (customers().stream().noneMatch(c -> c.id() == r.customerId())) throw Problem.invalid("Choose a customer from the list");
        if (!products().stream().map(Item::id).toList().containsAll(r.productIds())) {
            throw Problem.invalid("Choose products from the list");
        }
        return r;
    }

    private void saveDetails(long id, AgreementRequest r) {
        for (int product : r.productIds()) {
            db.sql("INSERT INTO agreement_products (agreement_id, product_id) VALUES (?, ?)").params(id, product).update();
        }
        for (Level level : r.levels()) {
            db.sql("INSERT INTO rebate_levels (agreement_id, from_amount, percent) VALUES (?, ?, ?)")
                    .params(id, level.from(), level.percent()).update();
        }
    }

    private void record(long id, Status status, String note) {
        db.sql("INSERT INTO agreement_history (agreement_id, status, note) VALUES (?, ?, ?)")
                .param(id).param(status.name()).param(note).update();
    }
}
