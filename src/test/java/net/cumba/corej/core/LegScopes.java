package net.cumba.corej.core;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.cumba.corej.authoring.AuthoredRuleAssembler;
import net.cumba.corej.authoring.AuthoredRuleAssembler.StandardVersion;
import org.jspecify.annotations.Nullable;

/**
 * The leg-aware reading of an authored rule's {@code Scope} (meta
 * {@code PLAN-bugfix-corej-rule-per-domain-copies} 3.11): a {@code Standards[].Standards[]} entry
 * may carry its own {@code Scope}, which replaces the rule's {@code Scope} in that entry's package.
 * A reader of {@code rules-src} that reads only the rule's {@code Scope} reads the <em>default</em>
 * and silently misses a version's reach — {@code ScopeReaderRosterCensusTest} lists every reader
 * and refuses one that is not leg-aware. The package view itself is the engine's
 * ({@link AuthoredRuleAssembler#scopeOf}); this class only answers the questions the corpus readers
 * ask of it.
 */
public final class LegScopes
{

    private static final String SCOPE = "Scope";

    private LegScopes()
    {
    }


    /**
     * Whether any {@code Standards} entry of the authored rule carries its own {@code Scope}.
     *
     * @param aCheck
     *            the authored rule tree
     * @return {@code true} when the rule has a per-version {@code Scope}
     */
    public static boolean hasLegScope(JsonNode aCheck)
    {
        return AuthoredRuleAssembler.hasLegScope(aCheck);
    }


    /**
     * Every package the authored rule belongs to, with the {@code Scope} it carries there (its
     * leg's own, else the rule's), in authored order; a rule without {@code Standards} maps the key
     * {@code "*"} to its {@code Scope}.
     *
     * @param aCheck
     *            the authored rule tree
     * @return package ({@code "<name> <version>"}) → effective scope (never {@code null}: an absent
     *         scope is an empty mapping)
     */
    public static Map<String, JsonNode> packageScopes(JsonNode aCheck)
    {
        Map<String, JsonNode> out = new LinkedHashMap<>();
        List<StandardVersion> packages = AuthoredRuleAssembler.standardsOf(aCheck);
        if (packages.isEmpty())
        {
            out.put("*", orEmpty(aCheck.get(SCOPE)));
            return out;
        }
        for (StandardVersion p : packages)
        {
            out.put(p.name() + " " + p.version(),
                    orEmpty(AuthoredRuleAssembler.scopeOf(aCheck, p.name(), p.version())));
        }
        return out;
    }


    /**
     * The distinct effective scopes of the rule over its packages (data equality), first-seen order
     * — one entry for a rule without a leg {@code Scope}.
     *
     * @param aCheck
     *            the authored rule tree
     * @return the distinct package scopes
     */
    public static List<JsonNode> distinctScopes(JsonNode aCheck)
    {
        return distinct(packageScopes(aCheck).values());
    }


    /**
     * The distinct scopes among {@code aScopes} by data equality, first-seen order.
     *
     * @param aScopes
     *            scope nodes, e.g. one per generated package of an id
     * @return the distinct ones
     */
    public static List<JsonNode> distinct(Collection<JsonNode> aScopes)
    {
        Map<String, JsonNode> seen = new LinkedHashMap<>();
        for (JsonNode s : aScopes)
        {
            seen.putIfAbsent(sortedText(s), s);
        }
        return List.copyOf(seen.values());
    }


    /**
     * The rule's <b>own</b> domains, leg-aware and conservative: the {@code Scope.Domains.Include}
     * entries (upper-cased) that every package scope includes — a domain is own only where the rule
     * runs on it at every version it binds. A package scope without an {@code Include} list (class-
     * or exclude-scoped) owns nothing, as for a rule without leg scopes. Readers that classify a
     * dotted reference as local or foreign use this: under a per-version {@code Scope} a reference
     * that is foreign at one version is reported as foreign (a lint fails loudly rather than
     * passing a version it did not look at).
     *
     * @param aScopes
     *            the package scopes of one rule ({@link #distinctScopes} or one per package)
     * @return the own domains, in the first scope's order
     */
    public static Set<String> ownDomains(Collection<JsonNode> aScopes)
    {
        Set<String> out = null;
        for (JsonNode scope : aScopes)
        {
            Set<String> include = new LinkedHashSet<>();
            scope.path("Domains").path("Include")
                    .forEach(d -> include.add(d.asText().toUpperCase(Locale.ROOT)));
            if (out == null)
            {
                out = include;
            }
            else
            {
                out.retainAll(include);
            }
        }
        return out == null ? Set.of() : out;
    }


    /**
     * The rule as an own-domain reader may load it: for a rule with a leg {@code Scope}, a copy
     * whose {@code Scope.Domains.Include} is {@link #ownDomains} over its package scopes (and whose
     * leg scopes are gone); every other rule unchanged (the same instance). ⚠ Only for readers
     * whose one use of {@code Scope} is the own-domain set ({@code GuardPositionAudit},
     * {@code IntentAbsenceOptOut}) — the other axes keep the default.
     *
     * @param aCheck
     *            the authored rule tree
     * @return the tree to bind to the rule model
     */
    public static JsonNode ownDomainsView(JsonNode aCheck)
    {
        if (!hasLegScope(aCheck) || !(aCheck instanceof ObjectNode o))
        {
            return aCheck;
        }
        ObjectNode copy = o.deepCopy();
        for (JsonNode authority : copy.path("Standards"))
        {
            for (JsonNode leg : authority.path("Standards"))
            {
                if (leg instanceof ObjectNode l)
                {
                    l.remove(SCOPE);
                }
            }
        }
        ObjectNode scope = copy.get(SCOPE) instanceof ObjectNode s ? s : copy.putObject(SCOPE);
        ObjectNode domains = scope.get("Domains") instanceof ObjectNode d ? d
                : scope.putObject("Domains");
        ArrayNode include = JsonNodeFactory.instance.arrayNode();
        ownDomains(distinctScopes(aCheck)).forEach(include::add);
        domains.set("Include", include);
        return copy;
    }


    /**
     * Refuses a rule that carries a leg {@code Scope}: for a reader that reads only the rule's
     * {@code Scope} by design (a publisher-family derivation that ties one sheet row to one scope,
     * an offline migration tool) — loud, never a default-only reading.
     *
     * @param aCheck
     *            the authored rule tree
     * @param aReader
     *            the reader's name, for the message
     * @throws IllegalStateException
     *             when the rule carries a leg {@code Scope}
     */
    public static void refuse(JsonNode aCheck, String aReader)
    {
        if (hasLegScope(aCheck))
        {
            throw new IllegalStateException(aCheck.path("Core").path("Id").asText("<unknown>")
                    + " carries a per-version (leg) Scope, which " + aReader
                    + " reads only as the rule's Scope — make it leg-aware (LegScopes) first");
        }
    }


    private static JsonNode orEmpty(@Nullable JsonNode aScope)
    {
        return aScope == null ? JsonNodeFactory.instance.objectNode() : aScope;
    }


    /**
     * A data-equality key: the node's text with every object's keys sorted.
     *
     * @param aNode
     *            any node
     * @return its key-sorted JSON text
     */
    public static String sortedText(JsonNode aNode)
    {
        return sorted(aNode).toString();
    }


    private static JsonNode sorted(JsonNode aNode)
    {
        if (aNode.isObject())
        {
            List<String> keys = new ArrayList<>();
            aNode.fieldNames().forEachRemaining(keys::add);
            keys.sort(null);
            ObjectNode out = JsonNodeFactory.instance.objectNode();
            for (String k : keys)
            {
                out.set(k, sorted(aNode.get(k)));
            }
            return out;
        }
        if (aNode.isArray())
        {
            ArrayNode out = JsonNodeFactory.instance.arrayNode();
            aNode.forEach(e -> out.add(sorted(e)));
            return out;
        }
        return aNode;
    }
}
