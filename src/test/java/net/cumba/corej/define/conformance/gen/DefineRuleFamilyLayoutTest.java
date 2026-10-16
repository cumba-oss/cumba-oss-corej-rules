package net.cumba.corej.define.conformance.gen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import net.cumba.corej.define.conformance.rule.ConformanceRule;
import net.cumba.corej.define.conformance.rule.RuleRepository;
import org.junit.jupiter.api.Test;

/**
 * The authored Define-XML corpus's family layout (PLAN-define-families-from-packages §5.5, guards 2
 * and 3). With {@code Rule_Set} a free string, nothing in the engine would notice a mistyped
 * family: {@code Rule_Set: "PMAD"} would make a package of its own, the round-trip test would
 * regenerate it identically, and the engine would load it. Two facts about the authored tree stop
 * that, and this test states them without naming any family:
 *
 * <ol>
 * <li><b>Guard 2 — the directory is the family, exactly.</b> Every file under
 * {@code rules-define-src/checks/DIR/} carries {@code Rule_Set} equal to {@code DIR},
 * case-sensitively, and {@code DIR} is an upper-case token ({@code [A-Z][A-Z0-9]*}). The generator
 * groups by the field, not the directory, so this is what keeps the two in step — and every
 * {@code .yaml} under {@code checks/} sits exactly one directory deep (a file at the root or two
 * levels down belongs to no family; DF review L3).</li>
 * <li><b>Guard 3 — one category rule per family (DF1 (a)).</b> Within one family either every rule
 * carries {@code Source_Type} or none does. A finding's category is {@code Source_Type} when
 * present and the family otherwise, so one rule of a family drifting to the other shape would
 * report under another category with nothing red. (History: the 2026-10-12 round's
 * {@code DEFINE-XML-9001} was the case this was written for; it has since been minted with
 * {@code Source_Type}.)</li>
 * </ol>
 */
class DefineRuleFamilyLayoutTest
{

    private static final Pattern FAMILY_TOKEN = Pattern.compile("[A-Z][A-Z0-9]*");

    /** Non-vacuity floors: the authored corpus has two families and more than 400 rules. */
    private static final int MIN_DIRECTORIES = 2;

    private static final int MIN_FILES = 400;

    /**
     * Directory name → its rule files, every family under {@code checks/}: the SOURCE tree is
     * walked (DF review L3), every {@code .yaml} must sit exactly one directory below it — a file
     * at the root or deeper would be generated into no package and go unnoticed by a per-directory
     * listing — and the files are grouped by their parent.
     */
    private static Map<String, List<Path>> filesByDirectory() throws IOException
    {
        Map<String, List<Path>> out = new TreeMap<>();
        List<Path> files;
        try (Stream<Path> walk = Files.walk(DefineRuleCorpusGenerator.SOURCE))
        {
            files = walk.filter(p -> p.toString().endsWith(".yaml")).sorted().toList();
        }
        List<Path> misplaced = new ArrayList<>();
        for (Path file : files)
        {
            Path dir = file.getParent();
            if (dir == null || !DefineRuleCorpusGenerator.SOURCE.equals(dir.getParent()))
            {
                misplaced.add(file);
                continue;
            }
            out.computeIfAbsent(dir.getFileName().toString(), _ -> new ArrayList<>()).add(file);
        }
        assertEquals(List.of(), misplaced, "every authored rule sits exactly one directory below "
                + DefineRuleCorpusGenerator.SOURCE.toAbsolutePath() + " (its family)");
        return out;
    }


    private static ConformanceRule parse(Path aFile) throws IOException
    {
        return RuleRepository.parse(Files.readString(aFile, StandardCharsets.UTF_8),
                aFile.toString());
    }


    @Test
    void everyFileCarriesItsDirectoryAsRuleSetExactly() throws IOException
    {
        Map<String, List<Path>> byDir = filesByDirectory();
        assertTrue(byDir.size() >= MIN_DIRECTORIES,
                "fewer than " + MIN_DIRECTORIES + " family directories under "
                        + DefineRuleCorpusGenerator.SOURCE.toAbsolutePath() + ": "
                        + byDir.keySet());
        int files = 0;
        List<String> wrong = new ArrayList<>();
        for (Map.Entry<String, List<Path>> dir : byDir.entrySet())
        {
            assertTrue(FAMILY_TOKEN.matcher(dir.getKey()).matches(),
                    "family directory is not an upper-case token: " + dir.getKey());
            for (Path file : dir.getValue())
            {
                files++;
                String ruleSet = parse(file).ruleSet();
                if (!dir.getKey().equals(ruleSet))
                {
                    wrong.add(file + " has Rule_Set "
                            + (ruleSet == null ? "(absent)" : "\"" + ruleSet + "\""));
                }
            }
        }
        assertTrue(files >= MIN_FILES, "fewer than " + MIN_FILES + " authored rules: " + files);
        assertEquals(List.of(), wrong,
                "Rule_Set must equal the directory name exactly (case-sensitive)");
    }


    @Test
    void withinOneFamilyEitherEveryRuleCarriesSourceTypeOrNoneDoes() throws IOException
    {
        Map<String, List<Path>> byDir = filesByDirectory();
        assertTrue(byDir.size() >= MIN_DIRECTORIES, "no families to check");
        List<String> mixed = new ArrayList<>();
        for (Map.Entry<String, List<Path>> dir : byDir.entrySet())
        {
            List<Path> with = new ArrayList<>();
            List<Path> without = new ArrayList<>();
            for (Path file : dir.getValue())
            {
                (parse(file).sourceType() != null ? with : without).add(file);
            }
            if (!with.isEmpty() && !without.isEmpty())
            {
                // Name the minority: that is the file somebody edited.
                List<Path> odd = with.size() < without.size() ? with : without;
                mixed.add(dir.getKey() + ": " + with.size() + " with Source_Type, " + without.size()
                        + " without; the odd ones: " + odd);
            }
        }
        assertEquals(List.of(), mixed,
                "a family's rules must all carry Source_Type or all omit it, or one rule's"
                        + " findings would report under another category");
    }

}
