package net.cumba.corej.core.expr.convert;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import net.cumba.corej.core.CorpusPaths;
import org.jspecify.annotations.Nullable;

/**
 * The rule-id map in the generated corpus ({@code PLAN-bugfix-corej-rule-per-domain-copies} 3.9,
 * owner ruling R4: a removed id is <i>"mapped to the surviving id"</i>): the register
 * {@code registers/rule-inventory/merged-rule-ids.tsv} is the one source — the merge RECORD of
 * every removed id — and its rows <em>after the id-map baseline</em> are written into the generated
 * packages.
 *
 * <p>
 * <b>The baseline</b> (owner 2026-11-24: <i>"do not add actual mappings and assume the next release
 * will be the first release that counts"</i>; the record is kept, <i>"but not shipped"</i>): a
 * removed id needs a map row only if a counted corpus release carried it. The marker
 * {@code registers/rule-inventory/merged-rule-ids-baseline.tsv} says which rows that is:
 * {@code baseline none} — no corpus release after the id freeze yet, so no row ships; at the first
 * one (the baseline) the release step writes {@code baseline <tag>} and one
 * {@code unshipped <old_id>} per row the register then holds, and every row added after it ships. A
 * register with rows and no marker fails the load (never a silent default).
 * </p>
 *
 * <p>
 * ⭐ <b>Since {@code PLAN-feature-rule-editor-packaging} P2 (PK-C9) this is the corpus's file loader
 * only.</b> The register and marker parsing, the marker's form checks, the shipped-row selection
 * and the writing into packages and manifest live in the engine's {@code cumba-corej-authoring}
 * module ({@link net.cumba.corej.authoring.RuleIdMapPackaging}, over the two register
 * <em>texts</em>), where the rule editor's package export reads the same registers from a branch.
 * This class reads the two files of a corpus tree and hands their texts to
 * {@link net.cumba.corej.authoring.RuleIdMapPackaging#parse}; its constants re-export the authoring
 * ones for the corpus tests that cite them.
 * </p>
 */
public final class RuleIdMapPackaging
{

    /** The register, relative to the module directory. */
    public static final Path REGISTER = net.cumba.corej.authoring.RuleIdMapPackaging.REGISTER;

    /** The baseline marker, relative to the module directory. */
    public static final Path BASELINE = net.cumba.corej.authoring.RuleIdMapPackaging.BASELINE;

    /** The marker's value before the baseline release: no row ships. */
    public static final String NO_BASELINE = net.cumba.corej.authoring.RuleIdMapPackaging.NO_BASELINE;

    /** The record's class of a hand fold ({@code hand-folds.tsv}); packaged as {@code ALIGN}. */
    public static final String FOLD = net.cumba.corej.authoring.RuleIdMapPackaging.FOLD;

    /** The engine class a hand fold is packaged as. */
    public static final String FOLD_PACKAGED_AS = net.cumba.corej.authoring.RuleIdMapPackaging.FOLD_PACKAGED_AS;

    private RuleIdMapPackaging()
    {
    }


    /**
     * The map of the module's register and baseline marker ({@link CorpusPaths#moduleDir()}); empty
     * when the module has no register (a synthetic fixture tree, the OSS twin, which carries no
     * register before the baseline).
     *
     * @return the map
     * @throws IOException
     *             if the register or the marker cannot be read, or either is malformed
     */
    public static net.cumba.corej.authoring.RuleIdMapPackaging load() throws IOException
    {
        Path module = CorpusPaths.moduleDir();
        return load(module.resolve(REGISTER), module.resolve(BASELINE));
    }


    /**
     * The map of one register file under one baseline marker
     * ({@link net.cumba.corej.authoring.RuleIdMapPackaging#parse}); empty when the register does
     * not exist, and a register with rows but no marker fails the parse.
     *
     * @param aRegister
     *            the {@code merged-rule-ids.tsv}
     * @param aBaseline
     *            the {@code merged-rule-ids-baseline.tsv}: which register rows ship
     * @return the map: the shipped rows, and every recorded old id
     * @throws IOException
     *             if a file cannot be read, or the parse refuses the texts
     */
    public static net.cumba.corej.authoring.RuleIdMapPackaging load(Path aRegister, Path aBaseline)
        throws IOException
    {
        return net.cumba.corej.authoring.RuleIdMapPackaging.parse(textOrNull(aRegister),
                textOrNull(aBaseline));
    }


    /**
     * The rule ids a converted package carries
     * ({@link net.cumba.corej.authoring.RuleIdMapPackaging#ruleIdsOf}).
     *
     * @param aPackage
     *            a package node
     * @return its rule ids
     */
    public static Set<String> ruleIdsOf(JsonNode aPackage)
    {
        return net.cumba.corej.authoring.RuleIdMapPackaging.ruleIdsOf(aPackage);
    }


    private static @Nullable String textOrNull(Path aFile) throws IOException
    {
        return Files.isRegularFile(aFile) ? Files.readString(aFile, StandardCharsets.UTF_8) : null;
    }
}
