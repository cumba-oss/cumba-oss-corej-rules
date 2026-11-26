package net.cumba.corej.core;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Suppresses named SpotBugs patterns on one method, constructor or field, and makes the reason
 * mandatory.
 *
 * <p>
 * SpotBugs honours ANY annotation whose simple name is {@code SuppressFBWarnings} (its
 * {@code NoteSuppressedWarnings} detector matches the class name by suffix) and reads the bug
 * patterns from {@code value}. This repo declares its own instead of depending on
 * {@code spotbugs-annotations}: no third-party test dependency (and no transitive {@code jsr305}
 * next to JSpecify), and the class travels with the shared test sources to the OSS twin. CLASS
 * retention, because SpotBugs reads bytecode.
 *
 * <p>
 * Policy (owner ruling 2026-11-26): a finding is FIXED in the code. Only a genuine false positive
 * is suppressed, here, as narrowly as the finding allows (the method or field, never a type) and
 * with the reason in {@link #justification()}. Never a pattern exclude in a filter file.
 */
@Retention(RetentionPolicy.CLASS)
@Target(
{
        ElementType.METHOD, ElementType.CONSTRUCTOR, ElementType.FIELD
})
public @interface SuppressFBWarnings
{

    /**
     * The SpotBugs bug patterns suppressed, e.g. {@code "VA_FORMAT_STRING_USES_NEWLINE"}.
     *
     * @return the pattern names
     */
    String[] value();


    /**
     * Why the finding is a false positive here.
     *
     * @return the reason
     */
    String justification();
}
