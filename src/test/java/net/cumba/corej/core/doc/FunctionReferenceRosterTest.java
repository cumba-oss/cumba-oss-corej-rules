package net.cumba.corej.core.doc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import net.cumba.corej.core.CorpusPaths;
import net.cumba.corej.core.expr.eval.FunctionDescriptor;
import net.cumba.corej.core.expr.eval.FunctionRegistry;
import org.junit.jupiter.api.Test;

/**
 * ⭐ The function reference ({@code rule-guide/reference/functions.md}) is held to the engine's
 * {@link FunctionRegistry}: every registered name must have its own {@code ### name} section — or
 * be one of the {@link #ALIASES} (a negated or alternative spelling), each of which must be named
 * in backticks ({@code `name`} / {@code `name(}) INSIDE its primary's section. The page is
 * maintained by hand, so without this a newly registered function is invisible to authors while
 * every gate stays green — {@code PLAN-dynamic-column-functions} review round 1 (lane C F7) found
 * {@code date}, {@code time} and two metadata accessors undocumented that way. Review round 2 (L1):
 * "a backticked mention anywhere" was too weak — {@code length} was "documented" by a parameter row
 * of {@code substring} — so a mention counts only for a listed alias, only in its primary's
 * section.
 *
 * <p>
 * Non-vacuity, checked on every run: the registry and the page each carry a floor of names, every
 * alias entry is itself registered and its primary has a section (a stale map cannot pass), a
 * fabricated name is reported, and the check run over the page with one real function's heading
 * removed — or one alias's mention removed from its primary's section — reports exactly that name.
 * </p>
 */
class FunctionReferenceRosterTest
{

    /** A floor, not a count: the registry held 164 names on 2026-09-30. */
    private static final int MIN_REGISTERED = 150;

    /**
     * A floor on the page's {@code ### name} sections: 167 measured 2026-09-30, the floor a little
     * below it so an edit that merges a couple of sections does not red, while a page read as
     * mostly empty (or a heading pattern that stopped matching) does.
     */
    private static final int MIN_SECTIONS = 160;

    /**
     * The registered names documented inside ANOTHER function's section — alias → primary. Measured
     * 2026-09-30: 23, every one a negated or alternative spelling its primary's section names; 22
     * since 2026-10-05, when {@code is_missing} stopped being {@code empty}'s alias (register D50)
     * and got its own section; EMPTY since {@code PLAN-language-retirements} (2026-10-25), which
     * retired every alias and negated twin — the language has one spelling per function, so every
     * registered name has its own section. The mechanism stays (and is held by the synthetic-page
     * controls below), so a future alias is a deliberate entry here, never a silent mention.
     */
    static final Map<String, String> ALIASES = Map.of();

    private static Path page()
    {
        return CorpusPaths.moduleDir().resolve("rule-guide/reference/functions.md");
    }


    /** The page's {@code ### name} sections: name → the section's text (up to the next heading). */
    static Map<String, String> sections(String doc)
    {
        Map<String, String> out = new LinkedHashMap<>();
        String current = null;
        StringBuilder text = new StringBuilder();
        for (String line : doc.split("\n", -1))
        {
            java.util.regex.Matcher heading = HEADING.matcher(line);
            if (heading.matches() || line.startsWith("## "))
            {
                if (current != null)
                {
                    out.put(current, text.toString());
                }
                current = heading.matches() ? heading.group(1) : null;
                text.setLength(0);
            }
            else
            {
                text.append(line).append('\n');
            }
        }
        if (current != null)
        {
            out.put(current, text.toString());
        }
        return out;
    }


    private static Set<String> undocumented(String doc, List<String> names)
    {
        return undocumented(doc, names, ALIASES);
    }


    private static Set<String> undocumented(String doc, List<String> names,
            Map<String, String> aliases)
    {
        Map<String, String> sections = sections(doc);
        Set<String> missing = new TreeSet<>();
        for (String name : names)
        {
            if (sections.containsKey(name))
            {
                continue;
            }
            String primary = aliases.get(name);
            String home = primary == null ? null : sections.get(primary);
            if (home == null
                    || !Pattern.compile("`" + Pattern.quote(name) + "(`|\\()").matcher(home).find())
            {
                missing.add(name);
            }
        }
        return missing;
    }


    @Test
    void everyRegisteredFunctionIsDocumented() throws IOException
    {
        String doc = Files.readString(page());
        List<String> names = registered();
        assertTrue(names.size() >= MIN_REGISTERED, "the registry lists " + names.size()
                + " functions, below the floor " + MIN_REGISTERED);
        Map<String, String> sections = sections(doc);
        assertTrue(sections.size() >= MIN_SECTIONS, "functions.md has " + sections.size()
                + " ### sections, below the floor " + MIN_SECTIONS);
        assertEquals(Set.of(), undocumented(doc, names),
                "registered functions with neither their own `### name` section nor (as a listed"
                        + " alias) a backticked mention inside their primary's section in "
                        + page());
    }


    /**
     * The alias map stays true: every alias is registered, sectionless, with a documented primary.
     */
    @Test
    void theAliasMapNamesRegisteredSectionlessFunctions() throws IOException
    {
        Map<String, String> sections = sections(Files.readString(page()));
        List<String> names = registered();
        ALIASES.forEach((alias, primary) ->
        {
            assertTrue(names.contains(alias), "stale alias entry, not registered: " + alias);
            assertTrue(!sections.containsKey(alias),
                    alias + " now has its own section — drop it from ALIASES");
            assertTrue(sections.containsKey(primary),
                    alias + "'s primary has no section: " + primary);
        });
        // PLAN-language-retirements: a retired name keeps no section (the page's "Retired
        // spellings" table names it with its replacement); 30 retired names checked
        Set<String> retired = net.cumba.corej.core.expr.RetiredSpellings.functions().keySet();
        assertTrue(retired.size() >= 30, "the retired-name register lists " + retired.size());
        assertEquals(Set.of(),
                new TreeSet<>(retired).stream().filter(sections::containsKey)
                        .collect(java.util.stream.Collectors.toCollection(TreeSet::new)),
                "retired names with a ### section of their own in " + page());
    }


    /** The instrument can fail: a fabricated name, a removed heading, a removed alias mention. */
    @Test
    void theRosterCheckSeesAMissingFunction() throws IOException
    {
        String doc = Files.readString(page());
        assertEquals(Set.of("zz_no_such_function"),
                undocumented(doc, List.of("zz_no_such_function", "printf")),
                "a fabricated name must be reported, a documented one not");
        String withoutLpad = doc.replaceAll("(?m)^### lpad\\s*$", "### removed");
        assertEquals(Set.of("lpad"), undocumented(withoutLpad, List.of("lpad", "printf")),
                "removing lpad's heading must make it undocumented — a mention elsewhere does not"
                        + " count for a non-alias");
        // the alias mechanism, on a synthetic page (the real one has no alias left since
        // PLAN-language-retirements): a listed alias counts only by a mention INSIDE its primary's
        // section — removed there, or named only in another section, it is reported
        Map<String, String> aliases = Map.of("zz_alias", "zz_primary");
        String synthetic = "## Group\n\n### zz_primary\n\nAlso spelled `zz_alias`.\n\n"
                + "### zz_other\n\nSee `zz_alias(x)`.\n";
        assertEquals(Set.of(), undocumented(synthetic, List.of("zz_alias", "zz_primary"), aliases),
                "a listed alias named in its primary's section is documented");
        String withoutInPrimary = synthetic.replace("Also spelled `zz_alias`.", "Nothing here.");
        assertTrue(withoutInPrimary.contains("`zz_alias(x)`"),
                "the control needs the alias named OUTSIDE its primary's section too");
        assertEquals(Set.of("zz_alias"),
                undocumented(withoutInPrimary, List.of("zz_alias", "zz_primary"), aliases),
                "an alias mentioned only outside its primary's section is undocumented");
        assertEquals(Set.of("zz_alias"),
                undocumented(synthetic, List.of("zz_alias", "zz_primary"), Map.of()),
                "an unlisted name with no section of its own is undocumented, mention or not");
    }


    private static List<String> registered()
    {
        return FunctionRegistry.all().stream().map(FunctionDescriptor::name).distinct().sorted()
                .toList();
    }

    private static final Pattern HEADING = Pattern.compile("^### (\\S+)\\s*$");
}
