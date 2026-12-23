package com.rebates;

import com.rebates.agreements.Level;
import com.rebates.rules.RebateRules;
import com.rebates.rules.RebateRules.Rule;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 0% up to 5 lakh, 2% from 5 to 10 lakh and 3% above that, unless a test says otherwise. */
class RebateRulesTest {
    private static final List<Level> LEVELS = List.of(level("0", "0"), level("500000", "2"), level("1000000", "3"));
    private final RebateRules rules = new RebateRules(Path.of("rules"));

    private static Level level(String from, String percent) {
        return new Level(new BigDecimal(from), new BigDecimal(percent));
    }

    private static BigDecimal rebate(RebateRules rules, String rule, String sales, List<Level> levels) {
        return rules.rebate(rule, new BigDecimal(sales), levels);
    }

    @ParameterizedTest(name = "{0} on {1} is {2}")
    @CsvSource({
            // The top rate reached applies to every rupee, so passing a level makes the rebate jump.
            "top-rate,        0.00,     0.00",
            "top-rate,   499999.99,     0.00",
            "top-rate,   500000.00,     0.00",
            "top-rate,   500000.01, 10000.00",
            "top-rate,  1000000.00, 20000.00",
            "top-rate,  1000000.01, 30000.00",
            "top-rate,  1200000.00, 36000.00",
            // Each rate applies to its own part, so the rebate grows smoothly.
            "each-band,       0.00,     0.00",
            "each-band,  500000.00,     0.00",
            "each-band,  500000.25,     0.01",
            "each-band,  750000.00,  5000.00",
            "each-band, 1000000.00, 10000.00",
            "each-band, 1000001.00, 10000.03",
            "each-band, 1200000.00, 16000.00",
    })
    void worksOutTheRebate(String rule, String sales, String expected) {
        assertEquals(new BigDecimal(expected), rebate(rules, rule, sales, LEVELS));
    }

    @Test
    void everyRuleHasATest() throws Exception {
        String[] cases = getClass().getDeclaredMethod("worksOutTheRebate", String.class, String.class, String.class)
                .getAnnotation(CsvSource.class).value();
        Set<String> tested = Arrays.stream(cases).map(c -> c.split(",")[0].strip()).collect(Collectors.toSet());
        assertEquals(tested, rules.all().stream().map(Rule::name).collect(Collectors.toSet()));
    }

    @ParameterizedTest
    @CsvSource({"top-rate", "each-band"})
    void salesBelowTheFirstLevelEarnNothing(String rule) {
        List<Level> one = List.of(level("100000", "5"));
        assertEquals(new BigDecimal("0.00"), rebate(rules, rule, "100000", one));
        assertEquals(new BigDecimal(rule.equals("top-rate") ? "10000.00" : "5000.00"), rebate(rules, rule, "200000", one));
    }

    @ParameterizedTest
    @CsvSource({"top-rate", "each-band"})
    void levelsMayBeInAnyOrder(String rule) {
        assertEquals(rebate(rules, rule, "1200000", LEVELS), rebate(rules, rule, "1200000", LEVELS.reversed()));
    }

    @Test
    void readsTheTitleFromTheScript() {
        assertEquals(List.of("Each rate on its own part", "Top rate on everything"),
                rules.all().stream().map(Rule::title).toList());
    }

    @Test
    void picksUpNewAndChangedScriptsWithoutARestart(@TempDir Path folder) throws IOException {
        RebateRules live = new RebateRules(folder);
        assertEquals(List.of(), live.all());

        Files.writeString(folder.resolve("flat.groovy"), "// Flat: same rate for all\nsales * 1 / 100");
        assertEquals(List.of(new Rule("flat", "Flat", "same rate for all")), live.all());
        assertEquals(new BigDecimal("500.00"), rebate(live, "flat", "50000", LEVELS));

        Files.writeString(folder.resolve("flat.groovy"), "// Flat: same rate for all\nsales * 2 / 100");
        assertEquals(new BigDecimal("1000.00"), rebate(live, "flat", "50000", LEVELS));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "sales *            | failed",
            "missing + 1        | failed",
            "[1, 2]             | did not return a number",
            "null               | did not return a number",
            "sales * 2          | not between 0 and the sales",
            "-1                 | not between 0 and the sales",
    })
    void namesTheScriptThatIsBroken(String script, String message, @TempDir Path folder) throws IOException {
        Files.writeString(folder.resolve("broken.groovy"), script);
        Problem problem = assertThrows(Problem.class, () -> rebate(new RebateRules(folder), "broken", "100", LEVELS));
        assertTrue(problem.getMessage().contains("broken") && problem.getMessage().contains(message), problem.getMessage());
    }

    @ParameterizedTest
    @CsvSource({"no-such-rule", "../rules/top-rate", "TOP-RATE"})
    void rejectsUnknownNames(String name) {
        assertThrows(Problem.class, () -> rebate(rules, name, "100", LEVELS));
    }
}
