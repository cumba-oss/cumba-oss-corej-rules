package net.cumba.corej.core.expr.convert;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import net.cumba.corej.core.CorpusPaths;
import net.cumba.corej.core.RulePackageLoader;
import net.cumba.corej.core.expr.convert.RuleStorageAssembler.Triple;
import net.cumba.corej.core.model.Authority;
import net.cumba.corej.core.model.AuthorityStandard;
import net.cumba.corej.core.model.Reference;
import net.cumba.corej.core.model.Rule;
import net.cumba.corej.core.model.RulePackage;
import net.cumba.corej.core.report.ReportAssembler;
import org.junit.jupiter.api.Test;

/**
 * §9c of {@code plans/done/PLAN-rules-corpus-build-integration.md} — <b>the guard that the R4 strip
 * rests on</b>.
 *
 * <h2>What R4 promises</h2>
 *
 * <p>
 * R4 replaces each released rule's {@code Authorities} tree —
 * {@code Authorities[] → Standards[] → References[] → Rule_Identifier.Id}, plus {@code Citations},
 * {@code Origin} and the per-reference versions — with the flat {@code [{Organization, Rule_Ids:
 * [...]}]}. That is 60.8 MiB of the 65.06 MiB it saves, and it is sound <em>only</em> because the
 * flat form still carries everything {@link ReportAssembler#collectRuleIds} reads. Those are the
 * {@code cdisc_rule_id} and {@code fda_rule_id} columns of the xlsx Rules Report, of the JSON
 * report's {@code Rules_Report}, and of {@code GET /api/checks/{id}/rules}, and the v2-only
 * {@code pmda_rule_id} column of the first two.
 * </p>
 *
 * <p>
 * ⚠ For the {@code core} family this is the <b>only</b> place the published rule id exists.
 * {@code Core.Id} is opaque ({@code CORE-000001}); the id a regulatory reviewer recognises
 * ({@code CG0176}, {@code TIG0405}) lives nowhere else in the package.
 * </p>
 *
 * <h2>⛔ Why the claim needed a {@code src/main} edit before it was true</h2>
 *
 * <p>
 * {@code ReportAssembler.collectRuleIdsFromAuthority} used to {@code return} immediately when
 * {@code getStandards() == null}, which every R4 authority is. So the R4 corpus blanked both
 * columns for every rule — <b>with no error anywhere</b>: {@code FAIL_ON_UNKNOWN_PROPERTIES} is
 * disabled and an unbound {@code Rule_Ids} key is swallowed by {@code Rule}'s
 * {@code @JsonAnySetter}. Every test stayed green. This test is what makes that visible, and it was
 * written to fail <em>before</em> the reader was taught to read {@code Rule_Ids}.
 * </p>
 *
 * <h2>Why it compares against the assembler and not against a saved pre-R4 corpus</h2>
 *
 * <p>
 * The plan's §9c phrases this as "R4 output vs pre-R4 output", but the pre-R4 corpus stops existing
 * at §6 — nothing generated is committed any more, so a test written that way would be unrunnable
 * within days. {@link RuleStorageAssembler#assemblePackage} produces the canonical node
 * <em>before</em> {@link ReleaseShapeTrimmer} touches it, from {@code rules-src/}, which R4 never
 * modifies. Comparing the released package against that is the same assertion with a source of
 * truth that survives: <b>the report columns computed from what ships equal the report columns
 * computed from what was authored.</b>
 * </p>
 */
class ReleasedRuleIdColumnsTest
{

    /**
     * The three organizations the report emits columns for: {@code cdisc_rule_id} and
     * {@code fda_rule_id} in every report, {@code pmda_rule_id} in the v2 JSON report and the xlsx
     * ({@code PLAN-report-v2-rule-metadata}).
     */
    private static final List<String> ORGANIZATIONS = CorpusPaths.PUBLISHER_FAMILIES;

    /**
     * LB4 (catalog G-21 (b), {@code PLAN-corpus-lint-blind-spots} D-L5, owner LB-Q1 2026-10-30):
     * the organizations this test deliberately does NOT compare, each with its reason — asserted,
     * not assumed (the excluded population is non-empty and the reason holds over it).
     */
    static final Map<String, String> EXCLUDED_ORGANIZATIONS = Map.of("COREJ",
            "our own family: the report has no corej_rule_id column — a COREJ rule's id is the core_id"
                    + " itself — and its relation to the publisher rules lives in"
                    + " registers/rule-inventory/corej-counterparts.tsv, never in References;"
                    + " every COREJ Reference cites the COREJ Conformance Rules");

    /** The origin every Reference of an excluded organization must cite (the reason above). */
    private static final String COREJ_ORIGIN = "COREJ Conformance Rules";

    /**
     * The roster-completeness check: the organizations a rule names that the report neither emits
     * ({@link #ORGANIZATIONS}) nor excludes ({@link #EXCLUDED_ORGANIZATIONS}) — a fifth
     * organization would otherwise ship with no column and no red.
     */
    static List<String> unknownOrganizations(Map<String, Rule> rules)
    {
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, Rule> e : rules.entrySet())
        {
            List<Authority> authorities = e.getValue().getAuthorities();
            for (Authority a : authorities == null ? List.<Authority> of() : authorities)
            {
                String org = a.getOrganization();
                if (!ORGANIZATIONS.contains(org) && !EXCLUDED_ORGANIZATIONS.containsKey(org))
                {
                    out.add(e.getKey() + ": " + org);
                }
            }
        }
        return out;
    }


    /**
     * The reason of {@link #EXCLUDED_ORGANIZATIONS} over the AUTHORED rules: an excluded
     * organization's Reference cites a foreign origin.
     */
    static List<String> foreignReferences(String id, Rule authored)
    {
        List<String> out = new ArrayList<>();
        for (Authority a : authored.getAuthorities() == null ? List.<Authority> of()
                : authored.getAuthorities())
        {
            if (!EXCLUDED_ORGANIZATIONS.containsKey(a.getOrganization())
                    || a.getStandards() == null)
            {
                continue;
            }
            for (AuthorityStandard s : a.getStandards())
            {
                for (Reference r : s.getReferences() == null ? List.<Reference> of()
                        : s.getReferences())
                {
                    if (!COREJ_ORIGIN.equals(r.getOrigin()))
                    {
                        out.add(id + ": " + a.getOrganization() + " cites " + r.getOrigin());
                    }
                }
            }
        }
        return out;
    }


    /** LB4 control: a released rule naming a fifth organization reds; COREJ is excluded. */
    @Test
    void aFifthOrganizationIsReported() throws IOException
    {
        Map<String, Rule> rules = new LinkedHashMap<>();
        for (String[] r : List.of(new String[]
        {
                "X-0001", "WHO"
        }, new String[]
        {
                "COREJ-SDTM-9999", "COREJ"
        }, new String[]
        {
                "C-0001", "CDISC"
        }))
        {
            rules.put(r[0],
                    MAPPER.readValue("{\"Core\":{\"Id\":\"" + r[0] + "\"},\"Authorities\":"
                            + "[{\"Organization\":\"" + r[1] + "\",\"Rule_Ids\":[\"R1\"]}]}",
                            Rule.class));
        }
        assertEquals(List.of("X-0001: WHO"), unknownOrganizations(rules));
    }

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    /**
     * Floor, not an equality — the corpus grows. Guards against the loop silently visiting nothing,
     * which is how a comparison test becomes vacuous.
     */
    private static final int MIN_RULES_COMPARED = 3500;

    /**
     * At least this many (rule, organization) pairs must carry a non-empty id in the {@code CDISC}
     * or {@code FDA} column. Without it the test would pass just as happily if R4 blanked both
     * columns and the assembler produced nothing either. {@code PMDA} is deliberately not counted
     * here: it alone exceeds this floor, so counting it would let the CDISC and FDA columns compare
     * empty against empty everywhere and stay green. PMDA has its own floor below.
     */
    private static final int MIN_NON_EMPTY = 3000;

    /**
     * At least this many rules must carry a non-empty PMDA id. The floor above counts the CDISC and
     * FDA columns only, so without this one the PMDA column could compare empty against empty
     * everywhere — the R4 blanking failure, for the column this floor was added with — and stay
     * green. Floor, not an equality: the corpus grows.
     */
    // ⚑ 3300 -> 3292 (2026-10-17, rule round 2026-10-15-b, catalog queue T12-T15): ten PMDA-AD
    // rules were parked (825eafb8) and no longer ship; measured, the floor sits on it.
    // ⚑ 3292 -> 3267 (2026-10-17, rule round 2026-10-15-b, lane cat-c): the catalog-queue parks and
    // version drops of PMDA-AD rules (T12-T15, Q137) left the released corpus. Measured by run.
    // ⚑ 3267 -> 3259 (2026-10-17, rule round 2026-10-15-b batch 9 #23, lane fix9): PMDA-AD1025 /
    // AD1026 parked, each had shipped in the four ADaMIG packages (-8); the AD0252-B / -E version
    // split moves none. Measured by run.
    // ⚑ 3259 -> 3258 (PMDA-AD0252 leaves ADaMIG 1.0, Q137 (a) by precedent) -> 3256 at the rule
    // round 2026-10-15-b close (fold items 24 / 29): PMDA-AD0295B / AD0296B leave the ADaMIG 1.1
    // package (batch 10 #41). Measured by run.
    // ⚑ 3256 -> 3251 (PACK K rule round 2026-11-01 G3.4): PMDA-SD2248-A parked, it had shipped
    // in the five SDTMIG PMDA packages (-5); the G3.1 / G3.2 version splits move none. Measured.
    private static final int MIN_NON_EMPTY_PMDA = 3251;

    @Test
    void theReleasedCorpusReportsTheSameRuleIdColumnsAsTheAuthoredSource() throws IOException
    {
        RuleStorageAssembler assembler = new RuleStorageAssembler();
        List<String> mismatches = new ArrayList<>();
        int compared = 0;
        int nonEmptyCdiscFda = 0;
        int nonEmptyPmda = 0;
        List<String> unknown = new ArrayList<>();
        List<String> foreign = new ArrayList<>();
        Set<String> excluded = new TreeSet<>();

        for (Triple t : assembler.discoverPackages())
        {
            String file = RuleStorageAssembler.packageFileName(t.family(), t.standard(),
                    t.version());
            RulePackage released = RulePackageLoader.load(CorpusPaths.rules(file));
            Map<String, Rule> releasedRules = released.getRules();
            assertNotNull(releasedRules, file + " has no rules");
            unknownOrganizations(releasedRules).forEach(u -> unknown.add(file + " / " + u));

            ObjectNode canonical = assembler.assemblePackage(t.family(), t.standard(), t.version());
            JsonNode authoredRules = canonical.get("rules");
            assertNotNull(authoredRules, file + ": the assembled node has no rules");

            for (Map.Entry<String, Rule> e : releasedRules.entrySet())
            {
                String coreId = e.getKey();
                JsonNode authoredNode = authoredRules.get(coreId);
                if (authoredNode == null)
                {
                    mismatches.add(file + " / " + coreId + ": released but not assembled");
                    continue;
                }
                Rule authored = MAPPER.treeToValue(authoredNode, Rule.class);
                compared++;
                foreign.addAll(foreignReferences(coreId, authored));
                if (authored.getAuthorities() != null && authored.getAuthorities().stream()
                        .anyMatch(a -> EXCLUDED_ORGANIZATIONS.containsKey(a.getOrganization())))
                {
                    excluded.add(coreId);
                }

                for (String org : ORGANIZATIONS)
                {
                    String fromAuthored = ReportAssembler.collectRuleIds(authored, org);
                    String fromReleased = ReportAssembler.collectRuleIds(e.getValue(), org);
                    if (!fromAuthored.isEmpty())
                    {
                        if ("PMDA".equals(org))
                        {
                            nonEmptyPmda++;
                        }
                        else
                        {
                            nonEmptyCdiscFda++;
                        }
                    }
                    if (!fromAuthored.equals(fromReleased))
                    {
                        mismatches.add(file + " / " + coreId + " / " + org + ": authored ["
                                + fromAuthored + "] but released [" + fromReleased + "]");
                    }
                }
            }
        }

        assertEquals(List.of(), unknown, "a released rule names an organization the report neither"
                + " emits nor excludes — add its column, or name it in EXCLUDED_ORGANIZATIONS");
        assertEquals(List.of(), foreign, "an excluded organization's rule cites a foreign origin —"
                + " the reason it is excluded no longer holds");
        assertTrue(!excluded.isEmpty(), "no released rule of an excluded organization — the"
                + " exclusion's reason was checked over nothing");
        assertTrue(compared >= MIN_RULES_COMPARED,
                "only " + compared + " rules compared; expected at least " + MIN_RULES_COMPARED
                        + ". A comparison over nothing is not a guard.");
        assertTrue(nonEmptyCdiscFda >= MIN_NON_EMPTY,
                "only " + nonEmptyCdiscFda
                        + " (rule, CDISC/FDA) pairs carried any id at all; expected" + " at least "
                        + MIN_NON_EMPTY + ". Both sides being empty is not"
                        + " agreement — it is the exact failure this test exists to catch.");
        assertTrue(nonEmptyPmda >= MIN_NON_EMPTY_PMDA,
                "only " + nonEmptyPmda + " rules carried a PMDA id; expected at least "
                        + MIN_NON_EMPTY_PMDA + ". An empty pmda_rule_id column on both sides is"
                        + " not agreement.");
        assertEquals(List.of(), mismatches.size() > 40 ? mismatches.subList(0, 40) : mismatches,
                mismatches.size() + " (rule, organization) report columns differ between the"
                        + " authored source and the released package. R4's whole justification is"
                        + " that cdisc_rule_id / fda_rule_id / pmda_rule_id stay bit-identical"
                        + " across the strip;" + " if this is red, they do not.");
    }
}
