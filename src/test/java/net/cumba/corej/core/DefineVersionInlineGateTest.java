package net.cumba.corej.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import net.cumba.corej.core.model.CompiledBinding;
import net.cumba.corej.core.model.Rule;
import net.cumba.corej.core.model.RulePackage;
import org.junit.jupiter.api.Test;

/**
 * {@code define_version()} is read through a Binding, never inline in a Check
 * ({@code PLAN-engine-gap-define-version-accessor}, member review RV-P38 LOW-4).
 *
 * <p>
 * Written inline, the call gets the loader's rule-wide {@code available(define_version())} gate
 * ({@code RulePackageLoader.gateTermsForCall}), and on a Define-XML without
 * {@code def:DefineVersion} — a computed missing answer — the WHOLE rule is SKIPPED ("precondition
 * not met"): every other leg of the Check goes silent with nothing red. Through a binding
 * ({@code $define_version = define_version()}) only the leg that reads the version goes quiet
 * (EGV-D3). The symptom is exact and load-time: the loader records the injected gate on the rule
 * ({@link Rule#getInjectedPreconditionGates()}), so this gate reads it on every shipped rule.
 * {@code CrossCorpusDerivationTest} reds any unexpected injected gate too; this one names the trap
 * and its remedy.
 * </p>
 */
class DefineVersionInlineGateTest
{

    /** The shipped rules that read the version, all through a binding (measured 2026-11-22: 2). */
    private static final int BINDING_READERS_FLOOR = 2;

    @Test
    void noShippedRuleReadsDefineVersionInline() throws IOException
    {
        List<String> offenders = new ArrayList<>();
        Set<String> bindingReaders = new TreeSet<>();
        // the generated rule corpus (the Define-XML conformance corpus carries no Check
        // expressions)
        for (Path dir : List.of(CorpusPaths.rules()))
        {
            List<Path> files;
            try (Stream<Path> s = Files.list(dir))
            {
                files = s.filter(p -> p.getFileName().toString().startsWith("rules-")
                        && p.getFileName().toString().endsWith(".json")).sorted().toList();
            }
            assertTrue(!files.isEmpty(), "no rules-*.json package under " + dir);
            for (Path file : files)
            {
                census(file.getFileName().toString(), RulePackageLoader.load(file), offenders,
                        bindingReaders);
            }
        }
        assertEquals(List.of(), offenders,
                "define_version() written inline in a Check: on a define without def:DefineVersion"
                        + " the loader's available(define_version()) gate SKIPs the whole rule."
                        + " Bind it ($define_version = define_version()) and read the binding");
        assertTrue(bindingReaders.size() >= BINDING_READERS_FLOOR,
                "expected at least " + BINDING_READERS_FLOOR + " shipped rules binding"
                        + " define_version(), found " + bindingReaders
                        + " — the census has stopped seeing its population");
    }


    /**
     * The planted control: an inline reader is reported, its binding-form sibling is not and is
     * counted as a binding reader.
     */
    @Test
    void anInlineReaderIsCaughtAndABindingReaderIsNot() throws IOException
    {
        String json = "{\"rules\":{"
                + rule("PLANT-INLINE", null,
                        "VSORRES == \\\"X\\\" or starts_with(define_version()," + " \\\"2.1\\\")")
                + "," + rule("PLANT-BOUND", "define_version()",
                        "VSORRES == \\\"X\\\" or starts_with($define_version, \\\"2.1\\\")")
                + "}}";
        RulePackage pkg = RulePackageLoader.loadFromString(json);
        for (Rule r : pkg.getRules().values())
        {
            assertNull(r.getLoadError(), r.getLoadError());
        }
        List<String> offenders = new ArrayList<>();
        Set<String> bindingReaders = new TreeSet<>();
        census("plant", pkg, offenders, bindingReaders);
        assertEquals(1, offenders.size(), offenders::toString);
        assertTrue(offenders.get(0).contains("PLANT-INLINE"), offenders::toString);
        assertEquals(Set.of("PLANT-BOUND"), bindingReaders);
    }


    private static void census(String aFile, RulePackage aPackage, List<String> aOffenders,
            Set<String> aBindingReaders)
    {
        for (Map.Entry<String, Rule> e : aPackage.getRules().entrySet())
        {
            Rule rule = e.getValue();
            if (rule == null)
            {
                continue;
            }
            String id = rule.getCore() != null && rule.getCore().getId() != null
                    ? rule.getCore().getId()
                    : e.getKey();
            String gates = rule.getInjectedPreconditionGates();
            if (gates != null && gates.contains("define_version("))
            {
                aOffenders.add(aFile + "/" + id + ": injected gate " + gates);
            }
            List<CompiledBinding> bindings = rule.getCompiledBindings();
            if (bindings != null
                    && bindings.stream().anyMatch(b -> net.cumba.corej.core.expr.ExpressionPrinter
                            .print(b.expression()).contains("define_version(")))
            {
                aBindingReaders.add(id);
            }
        }
    }


    private static String rule(String aId, @org.jspecify.annotations.Nullable String aBinding,
            String aCheck)
    {
        String bindings = aBinding == null ? ""
                : "\"Bindings\":[{\"name\":\"$define_version\",\"expression\":\"" + aBinding
                        + "\"}],";
        return "\"" + aId + "\":{\"Core\":{\"Id\":\"" + aId
                + "\",\"Status\":\"Published\",\"Version\":\"1\"},"
                + "\"Description\":\"planted control\",\"Scope\":{\"Domains\":{\"Include\":[\"VS\"]}},"
                + bindings + "\"Check\":{\"expression\":\"" + aCheck + "\"},"
                + "\"Outcome\":{\"Message\":\"m\"}}";
    }
}
