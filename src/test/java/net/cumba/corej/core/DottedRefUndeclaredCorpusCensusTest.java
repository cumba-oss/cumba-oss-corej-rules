package net.cumba.corej.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import net.cumba.corej.core.expr.typed.StageAChecker;
import net.cumba.corej.core.expr.typed.StageAErrorKind;
import net.cumba.corej.core.expr.typed.StageAFinding;
import net.cumba.corej.core.expr.typed.StageAReport;
import net.cumba.corej.core.model.Rule;
import org.junit.jupiter.api.Test;

/**
 * {@code PLAN-qualified-name-uniformity-review} N25 — the corpus census of the OBSERVE-ONLY Stage A
 * kind {@link StageAErrorKind#DOTTED_REF_UNDECLARED}: a dotted read (Check, Bindings, a colref /
 * find_vars name, a qualified template operand, an {@code Output_Variables} entry) whose qualifier
 * names no {@code Match_Datasets} entry. Observe-only means the engine only LOGS it (DEBUG) and
 * offers it to {@link StageAChecker#setObserver}; until this test nothing in either repository read
 * it, so a new undeclared qualifier in the corpus — a rule that silently reads its type default on
 * every row, or drops an output column from every finding — reddened nothing.
 *
 * <p>
 * The census is an EXACT ratchet over {@code (rule, name)} across every generated package (DRAFT
 * included — a parked candidate is still authored text): a new pair reds until the rule is fixed or
 * the pair is recorded here with its reason; a fixed one reds until its row is removed.
 * </p>
 *
 * <p>
 * Non-vacuity, on every run: a synthetic rule with an undeclared {@code DM.AGE} must be seen by the
 * same collector (the kind and the observer still fire), every package must load, and the number of
 * rule checks observed must clear a floor (the corpus was actually walked).
 * </p>
 */
class DottedRefUndeclaredCorpusCensusTest
{

    /**
     * The recorded pairs — EMPTY since T2 r1: CDISC-AD0640–0645 (QNU N17, measured 2026-10-01)
     * named {@code AE.X} in {@code Output_Variables} with no {@code Match_Datasets}, an entry
     * omitted from every finding at run time; the six lines were deleted (the bare {@code X} stays,
     * and reported nothing less — no finding moved). The Output_Variables arm is kept covered by
     * the control below.
     */
    private static final Set<String> EXPECTED = Set.of();

    /**
     * The generated corpus has EXACTLY this many packages (T2 r1: a floor of 30 let a corpus that
     * lost a third of its packages pass).
     */
    // 47 -> 52, COREJ landing (2026-10-25): + the 5 COREJ packages (ADaMIG 1.2 / 1.3, SDTMIG
    // 3.2 / 3.3 / 3.4). 52 -> 55, SEND COREJ unit (PLAN-corej-send-family phase 1, 2026-10-26):
    // + rules-corej-sendig-3-0, -3-1 and -3-1-1.
    // 55 -> 49 (PACK K rule round 2026-11-01 G9.3): DRAFT-110004 dropped its SENDIG bindings and
    // was the only rule of six draft packages (rules-draft-sendig-3-0 / -3-1 / -ar-1-0 / -dart-1-1
    // / -dart-1-2 / -genetox-1-0), which the build no longer writes.
    // 49 -> 52, COREJ-CDASH unit (meta PLAN-corej-cdash-family phase B): + corej-cdashig-2-1 / 2-2
    // / 2-3.
    // 52 -> 54, meta PLAN-family-sheet-coverage U6 (FD16 legs): + rules-corej-adamig-1-0 / 1-1,
    // the ADaMIG 1.0 / 1.1 legs of the COREJ-ADAM rules the removed CDISC-AD97xx mints carried.
    // 54 -> 57, PACK L lane SUBIG (owner re-ruling of Q162): + rules-corej-sendig-dart-1-1 /
    // -dart-1-2
    // / -genetox-1-0, the COREJ-SEND sub-IG legs.
    // 57 -> 59, meta PLAN-corej-coverage-four-families U8 unit SDTM (COV-D9 / COV-D10): +
    // rules-corej-sdtmig-3-1-2 / rules-corej-sdtmig-3-1-3.
    // 59 -> 61, meta PLAN-corej-coverage-four-families U8 unit C1a (COV-D9 / COV-D10): +
    // rules-corej-cdashig-2-0 / rules-corej-cdashig-1-1-1.
    // 61 -> 63, meta PLAN-corej-sdtm-companion-igs (rule round 2026-11-SA, lane SA-CIG): +
    // rules-corej-sdtmig-md-1-0 / -1-1, built once rules carry SDTMIG-MD legs (not yet required).
    private static final int PACKAGE_COUNT = 63;

    /**
     * Floor of rule checks the observer must see over the whole corpus — one per loaded rule;
     * measured 12 852 at corej a4a8711 / rules c5363e27, the floor just below it (T2 r1).
     */
    private static final int OBSERVED_FLOOR = 12_000;

    private static final Pattern NAME = Pattern
            .compile("^(?:Output_Variables entry |the column name )?(\\S+) ");

    /** The (rule, name) of every DOTTED_REF_UNDECLARED finding of {@code finding}'s rule. */
    private static String key(String ruleId, StageAFinding finding)
    {
        Matcher m = NAME.matcher(finding.message());
        return ruleId + " | " + (m.find() ? m.group(1) : finding.message());
    }


    @Test
    void theCorpusCarriesExactlyTheRecordedUndeclaredQualifiers() throws IOException
    {
        List<Path> packages;
        try (Stream<Path> files = Files.list(CorpusPaths.rules()))
        {
            packages = files.filter(p -> p.getFileName().toString().startsWith("rules-")
                    && p.toString().endsWith(".json")).sorted().toList();
        }
        assertEquals(PACKAGE_COUNT, packages.size(), "the generated corpus is complete");
        Set<String> found = new TreeSet<>();
        AtomicInteger observed = new AtomicInteger();
        Thread self = Thread.currentThread();
        java.util.function.BiConsumer<Rule, StageAReport> previous = StageAChecker
                .setObserver((rule, report) ->
                {
                    if (Thread.currentThread() != self)
                    {
                        return; // another test class loading rules in parallel
                    }
                    observed.incrementAndGet();
                    for (StageAFinding f : report.findings())
                    {
                        if (f.kind() == StageAErrorKind.DOTTED_REF_UNDECLARED)
                        {
                            found.add(key(String.valueOf(rule.effectiveId()), f));
                        }
                    }
                });
        try
        {
            // NON-VACUITY: the collector sees a known undeclared qualifier on BOTH arms — the
            // Check (DM.AGE) and an Output_Variables entry (Q.S); with the recorded set empty the
            // output arm would otherwise be covered by nothing (T2 r1).
            RulePackageLoader.loadFromString("{\"rules\":{\"R\":{\"Core\":{\"Id\":\"T-N25-CTRL\"},"
                    + "\"Sensitivity\":\"Record\",\"Check\":{\"expression\":\"DM.AGE > 30\"},"
                    + "\"Outcome\":{\"Message\":\"m\",\"Output_Variables\":[\"STUDYID\",\"Q.S\"]}}}}");
            assertEquals(Set.of("T-N25-CTRL | DM.AGE", "T-N25-CTRL | Q.S"), found,
                    "the control must be seen on both arms — else the census below proves nothing");
            found.clear();
            int controlObserved = observed.getAndSet(0);
            assertEquals(1, controlObserved, "one rule, one observation");
            List<String> loadErrors = new ArrayList<>();
            for (Path pkg : packages)
            {
                for (var rule : RulePackageLoader.load(pkg).getRules().values())
                {
                    if (rule.getLoadError() != null)
                    {
                        loadErrors.add(rule.effectiveId() + ": " + rule.getLoadError());
                    }
                }
            }
            assertEquals(List.of(), loadErrors,
                    "a rule parked with a load error is never Stage-A observed, so the census"
                            + " would silently skip it");
        }
        finally
        {
            // restore, never clear: a reset blinds every later observer in the JVM
            // (PLAN-stage-a-parameter-type-arming review r1 tests 5 — it blinded that plan's probe)
            StageAChecker.setObserver(previous);
        }
        assertTrue(observed.get() >= OBSERVED_FLOOR,
                "rule checks observed over the corpus: " + observed.get());
        assertEquals(new TreeSet<>(EXPECTED), found,
                "DOTTED_REF_UNDECLARED over the corpus must equal the recorded set exactly — fix"
                        + " the rule (declare the join, or qualify / drop the name) or record the"
                        + " pair with its reason; remove a fixed pair");
    }
}
