package com.rebates.web;

import com.rebates.agreements.Agreement;
import com.rebates.agreements.AgreementRequest;
import com.rebates.agreements.AgreementService;
import com.rebates.agreements.Status.Action;
import com.rebates.report.RebateReport;
import com.rebates.rules.RebateRules;
import com.rebates.sales.SalesImport;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** The same features as the pages, as JSON. */
@RestController
@RequestMapping("/api")
public class Api {
    public record Note(String note) {}

    private final AgreementService agreements;
    private final SalesImport sales;
    private final RebateReport report;
    private final RebateRules rules;

    public Api(AgreementService agreements, SalesImport sales, RebateReport report, RebateRules rules) {
        this.agreements = agreements;
        this.sales = sales;
        this.report = report;
        this.rules = rules;
    }

    @GetMapping("/agreements")
    List<Agreement> all() { return agreements.all(); }

    @GetMapping("/agreements/{id}")
    Agreement one(@PathVariable long id) { return agreements.find(id); }

    @PostMapping("/agreements")
    @ResponseStatus(HttpStatus.CREATED)
    Agreement create(@RequestBody AgreementRequest request) { return agreements.create(request); }

    @PutMapping("/agreements/{id}")
    Agreement update(@PathVariable long id, @RequestBody AgreementRequest request) { return agreements.update(id, request); }

    @PostMapping("/agreements/{id}/{action:submit|approve|reject|reopen}")
    Agreement move(@PathVariable long id, @PathVariable String action, @RequestBody(required = false) Note note) {
        return agreements.move(id, Action.valueOf(action.toUpperCase()), note == null ? null : note.note());
    }

    @PostMapping(path = "/sales", consumes = "text/csv")
    SalesImport.Result importSales(@RequestBody String csv) { return sales.run(csv); }

    @GetMapping("/report")
    RebateReport.Report report() { return report.build(); }

    @GetMapping("/rules")
    List<RebateRules.Rule> rules() { return rules.all(); }
}
