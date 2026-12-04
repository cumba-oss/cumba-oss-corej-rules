package net.cumba.corej.core.expr.convert;

/**
 * The licence notice every authored rule file opens with — {@code rules-src/checks/**},
 * {@code rules-src/docs/**} and {@code rules-define-src/**}: a copyright line and the SPDX
 * identifier of the corpus licence, two YAML comment lines before the first key.
 *
 * <p>
 * It is a <b>fixed, tool-owned prefix</b>, not a free comment. {@link RuleCanonicalizer} drops
 * every YAML comment of a check file; this header alone it keeps (a file walk writes it back where
 * it is missing), and its comment count does not see it. The line-splicing writers
 * ({@link RuleSrcExpressionWriter}, {@link RedundantAbsenceGuardStripper}, and the internal
 * corpus's backfills and editing scripts) keep every untouched line, so it survives them unchanged.
 * The COREJ generator emits it for the files it writes, and {@code AuthoredRuleLicenseHeaderTest}
 * holds every authored file to exactly this text. It is the corpus's licence as the rule editor
 * writes it into a new rule (the authoring {@code CorpusLicenseText.ruleFileHeader()} of
 * {@code rules-src/LICENSE}): {@link RuleTemplateSchemaTest} holds the two equal.
 * </p>
 */
public final class RuleFileHeader
{

    /** The copyright line. */
    public static final String COPYRIGHT_LINE = "# Copyright (C) 2025-2026 P-300.com";

    /** The licence line. */
    public static final String SPDX_LINE = "# SPDX-License-Identifier: AGPL-3.0-only";

    /** The whole header, both lines with their line ends. */
    public static final String HEADER = COPYRIGHT_LINE + "\n" + SPDX_LINE + "\n";

    private RuleFileHeader()
    {
    }


    /**
     * Whether {@code aText} opens with exactly the header.
     *
     * @param aText
     *            a rule file's text
     * @return {@code true} when the first two lines are the header
     */
    public static boolean hasHeader(String aText)
    {
        return aText.startsWith(HEADER);
    }


    /**
     * The file's text without its header — {@code aText} itself when it does not open with it.
     *
     * @param aText
     *            a rule file's text
     * @return the YAML body
     */
    public static String body(String aText)
    {
        return hasHeader(aText) ? aText.substring(HEADER.length()) : aText;
    }


    /**
     * The header followed by {@code aBody} (whose own header, if any, is not repeated).
     *
     * @param aBody
     *            a rule file's YAML body
     * @return the text a rule file holds
     */
    public static String withHeader(String aBody)
    {
        return HEADER + body(aBody);
    }
}
