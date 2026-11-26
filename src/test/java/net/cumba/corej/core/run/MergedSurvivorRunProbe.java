package net.cumba.corej.core.run;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.cumba.corej.core.RulePackageLoader;
import net.cumba.corej.core.model.Rule;
import net.cumba.corej.core.model.RulePackage;

/**
 * The combined-run probe of the per-domain copy merge (meta
 * {@code PLAN-bugfix-corej-rule-per-domain-copies} MD-22 / 7.2; RV-MRGb MED-2): a merged survivor
 * whose legs carry their own {@code Scope} sits in several packages, and a run that selects two of
 * them (SENDIG 3.1.1 + SENDIG-DART 1.1 for {@code COREJ-SEND-0908}) must load it as ONE rule — the
 * engine's {@link OneRulePerId} must judge the package variants {@code SCOPE_ONLY} (the first
 * package's rule carrying the other as a scope variant), never {@code DIFFERENT} (every variant
 * runs and may report one finding twice). The arms run per package and cannot see this; the probe
 * loads the generated packages the way {@code StudyValidationService.loadRules} does and collapses
 * them with the engine's own class.
 */
public final class MergedSurvivorRunProbe
{

    /**
     * What a combined run makes of one id.
     *
     * @param loaded
     *            how many packages carried the id
     * @param kept
     *            how many rules the run keeps under the id ({@code 1} = one rule per id)
     * @param scopeVariants
     *            the scope variants the kept rule carries
     */
    public record Verdict(int loaded, int kept, int scopeVariants)
    {

        /** One rule per id, run over the union of the variants' scopes. */
        public boolean scopeOnly()
        {
            return loaded >= 2 && kept == 1 && scopeVariants == loaded - 1;
        }
    }

    private MergedSurvivorRunProbe()
    {
    }


    /**
     * Loads the packages and collapses them as a run does.
     *
     * @param aPackages
     *            the package files, in the run's selection order
     * @param aId
     *            the rule id to judge
     * @return the verdict
     * @throws IOException
     *             when a package cannot be read
     */
    public static Verdict probe(List<Path> aPackages, String aId) throws IOException
    {
        List<OneRulePerId.Loaded> all = new ArrayList<>();
        int loaded = 0;
        for (Path p : aPackages)
        {
            RulePackage pkg = RulePackageLoader.load(p);
            Map<String, Rule> rules = pkg.getRules() == null ? Map.of() : pkg.getRules();
            for (Map.Entry<String, Rule> e : rules.entrySet())
            {
                all.add(new OneRulePerId.Loaded(p, e.getKey(), e.getValue()));
                if (aId.equals(e.getValue().effectiveId()))
                {
                    loaded++;
                }
            }
        }
        List<Rule> kept = OneRulePerId.collapse(all).stream()
                .filter(r -> aId.equals(r.effectiveId())).toList();
        return new Verdict(loaded, kept.size(),
                kept.size() == 1 ? kept.getFirst().getScopeVariants().size() : -1);
    }


    /**
     * Probes generated packages.
     *
     * @param args
     *            {@code <rule id> <package file> <package file> …}
     * @throws IOException
     *             when a package cannot be read
     */
    public static void main(String[] args) throws IOException
    {
        List<Path> packages = new ArrayList<>();
        for (int i = 1; i < args.length; i++)
        {
            packages.add(Path.of(args[i]));
        }
        Verdict v = probe(packages, args[0]);
        System.out.println("[merged-survivor-run-probe] " + args[0] + " over " + packages.size()
                + " package(s): loaded " + v.loaded() + ", kept " + v.kept() + ", scope variants "
                + v.scopeVariants() + " -> "
                + (v.scopeOnly() ? "SCOPE_ONLY (one rule per id)" : "NOT ONE RULE PER ID"));
        if (!v.scopeOnly())
        {
            System.exit(1);
        }
    }
}
