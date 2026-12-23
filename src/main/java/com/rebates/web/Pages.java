package com.rebates.web;

import com.rebates.Problem;
import com.rebates.agreements.Agreement;
import com.rebates.agreements.AgreementRequest;
import com.rebates.agreements.AgreementService;
import com.rebates.agreements.Status.Action;
import com.rebates.report.RebateReport;
import com.rebates.rules.RebateRules;
import com.rebates.rules.RebateRules.Rule;
import com.rebates.sales.SalesImport;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Controller
public class Pages {
    public record Trial(Rule rule, BigDecimal rebate) {}

    private final AgreementService agreements;
    private final SalesImport sales;
    private final RebateReport report;
    private final RebateRules rules;

    public Pages(AgreementService agreements, SalesImport sales, RebateReport report, RebateRules rules) {
        this.agreements = agreements;
        this.sales = sales;
        this.report = report;
        this.rules = rules;
    }

    @GetMapping("/")
    String home() { return "redirect:/agreements"; }

    @GetMapping("/agreements")
    String list(Model model) {
        model.addAttribute("agreements", agreements.all());
        model.addAttribute("rules", titles());
        return "agreements";
    }

    @GetMapping("/agreements/new")
    String create(Model model) { return form(model, null, AgreementForm.empty()); }

    @GetMapping("/agreements/{id}/edit")
    String edit(@PathVariable long id, Model model) { return form(model, id, AgreementForm.of(agreements.find(id))); }

    @PostMapping("/agreements")
    String create(@RequestParam MultiValueMap<String, String> sent, Model model, HttpServletResponse response) {
        return save(null, AgreementForm.of(sent), agreements::create, model, response);
    }

    @PostMapping("/agreements/{id}")
    String update(@PathVariable long id, @RequestParam MultiValueMap<String, String> sent, Model model,
                  HttpServletResponse response) {
        return save(id, AgreementForm.of(sent), request -> agreements.update(id, request), model, response);
    }

    private String save(Long id, AgreementForm form, Function<AgreementRequest, Agreement> action, Model model,
                        HttpServletResponse response) {
        try {
            return "redirect:/agreements/" + action.apply(form.toRequest()).id();
        } catch (Problem problem) {
            response.setStatus(problem.status().value());
            model.addAttribute("error", problem.getMessage());
            return form(model, id, form);
        }
    }

    private String form(Model model, Long id, AgreementForm form) {
        model.addAttribute("id", id);
        model.addAttribute("form", form);
        model.addAttribute("customers", agreements.customers());
        model.addAttribute("products", agreements.products());
        model.addAttribute("rules", rules.all());
        return "agreement-form";
    }

    /** Also shows what every rebate type would pay on one amount, using this agreement's levels. */
    @GetMapping("/agreements/{id}")
    String show(@PathVariable long id, @RequestParam(required = false) String amount, Model model) {
        Agreement agreement = agreements.find(id);
        BigDecimal covered = report.coveredSales(id);
        BigDecimal tried = covered.signum() > 0 ? covered : new BigDecimal("1200000");
        try {
            BigDecimal typed = AgreementForm.number(amount);
            if (typed != null && (typed.signum() < 0 || typed.scale() > 2 || typed.precision() - typed.scale() > 14)) {
                throw Problem.invalid("Enter an amount of 0 or more, with at most 2 decimals");
            }
            if (typed != null) tried = typed;
        } catch (Problem problem) {
            model.addAttribute("amountError", problem.getMessage());
        }
        BigDecimal finalTried = tried;
        model.addAttribute("agreement", agreement);
        model.addAttribute("rule", rules.describe(agreement.rule()));
        model.addAttribute("covered", covered);
        model.addAttribute("rebate", rules.rebate(agreement.rule(), covered, agreement.levels()));
        model.addAttribute("tried", tried);
        model.addAttribute("trials", rules.all().stream()
                .map(r -> new Trial(r, rules.rebate(r.name(), finalTried, agreement.levels()))).toList());
        model.addAttribute("history", agreements.history(id));
        return "agreement";
    }

    @PostMapping("/agreements/{id}/{action:submit|approve|reject|reopen}")
    String move(@PathVariable long id, @PathVariable String action, @RequestParam(required = false) String note,
                RedirectAttributes flash) {
        try {
            agreements.move(id, Action.valueOf(action.toUpperCase()), note);
        } catch (Problem problem) {
            flash.addFlashAttribute("error", problem.getMessage());
        }
        return "redirect:/agreements/" + id;
    }

    @GetMapping("/sales")
    String sales() { return "sales"; }

    @PostMapping("/sales")
    String importSales(@RequestParam MultipartFile file, Model model, HttpServletResponse response) throws IOException {
        try {
            if (file.isEmpty()) throw Problem.invalid("Choose a CSV file that is not empty");
            model.addAttribute("result", sales.run(new String(file.getBytes(), StandardCharsets.UTF_8)));
        } catch (Problem problem) {
            response.setStatus(problem.status().value());
            model.addAttribute("error", problem.getMessage());
        }
        return "sales";
    }

    @GetMapping("/report")
    String report(Model model) {
        model.addAttribute("report", report.build());
        model.addAttribute("rules", titles());
        return "report";
    }

    private Map<String, String> titles() {
        return rules.all().stream().collect(Collectors.toMap(Rule::name, Rule::title));
    }

    @ExceptionHandler
    ModelAndView problem(Problem problem) {
        return new ModelAndView("error", Map.of("message", problem.getMessage(), "status", problem.status().value()), problem.status());
    }
}
