package com.rebates.rules;

import com.rebates.Problem;
import com.rebates.agreements.Level;
import groovy.lang.Binding;
import groovy.lang.GroovyClassLoader;
import groovy.lang.Script;
import org.codehaus.groovy.runtime.InvokerHelper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * Runs the Groovy scripts in the rules folder, one per rebate type. Scripts are read again when
 * they change, so a rule can be added or edited without changing or restarting the Java app.
 */
@Component
public class RebateRules {
    /** The title and description come from the script's first line: {@code // Title: description}. */
    public record Rule(String name, String title, String description) {}

    private record Compiled(String source, Class<?> script) {}

    private final Path folder;
    private final Map<String, Compiled> compiled = new ConcurrentHashMap<>();

    public RebateRules(@Value("${rebates.rules-dir}") Path folder) {
        this.folder = folder;
    }

    public List<Rule> all() {
        try (Stream<Path> files = Files.list(folder)) {
            return files.map(f -> f.getFileName().toString())
                    .filter(f -> f.matches("[a-z0-9-]{1,50}\\.groovy"))
                    .map(f -> describe(f.substring(0, f.length() - ".groovy".length())))
                    .sorted(Comparator.comparing(Rule::title)).toList();
        } catch (IOException e) {
            throw Problem.brokenRule("Cannot read the rules folder " + folder.toAbsolutePath(), e);
        }
    }

    public Rule describe(String name) {
        String first = source(name).lines().findFirst().orElse("");
        String[] parts = first.replaceFirst("^//\\s*", "").split(":\\s*", 2);
        return first.startsWith("//") && parts.length == 2
                ? new Rule(name, parts[0], parts[1]) : new Rule(name, name, "");
    }

    /** The rebate in rupees, rounded to paise. */
    public BigDecimal rebate(String name, BigDecimal sales, List<Level> levels) {
        if (sales.signum() <= 0) return new BigDecimal("0.00");
        // Plain maps let a script write level.percent without knowing any Java class.
        List<Map<String, BigDecimal>> plain = levels.stream().sorted(Comparator.comparing(Level::from))
                .map(l -> Map.of("from", l.from(), "percent", l.percent())).toList();
        String source = source(name);
        Object result;
        try {
            // A new script object each time, so requests running together never share variables.
            Script script = InvokerHelper.createScript(compile(name, source),
                    new Binding(new HashMap<>(Map.of("sales", sales, "levels", plain))));
            result = script.run();
        } catch (Exception | LinkageError | AssertionError e) {
            throw Problem.brokenRule("The rebate rule " + name + " failed: " + e.getMessage(), e);
        }
        if (!(result instanceof Number number)) {
            throw Problem.brokenRule("The rebate rule " + name + " did not return a number", null);
        }
        BigDecimal rebate = new BigDecimal(number.toString()).setScale(2, RoundingMode.HALF_UP);
        if (rebate.signum() < 0 || rebate.compareTo(sales) > 0) {
            throw Problem.brokenRule("The rebate rule " + name + " returned " + rebate
                    + ", which is not between 0 and the sales of " + sales, null);
        }
        return rebate;
    }

    private Class<?> compile(String name, String source) {
        return compiled.compute(name, (key, old) -> {
            if (old != null && old.source().equals(source)) return old;
            return new Compiled(source, new GroovyClassLoader(getClass().getClassLoader()).parseClass(source, name + ".groovy"));
        }).script();
    }

    private String source(String name) {
        // The pattern also stops a name such as ../secret from leaving the folder.
        if (name != null && name.matches("[a-z0-9-]{1,50}")) {
            Path file = folder.resolve(name + ".groovy");
            try {
                if (Files.isRegularFile(file)) return Files.readString(file);
            } catch (IOException e) {
                throw Problem.brokenRule("Cannot read the rebate rule " + name, e);
            }
        }
        throw Problem.invalid("There is no rebate rule called " + name);
    }
}
