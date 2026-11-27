# Changing the rule language

<!-- Grounded: RuleLanguage.java (LEVEL, RELEASED_LEVEL, surface(), language-surface.txt,
     language-surface-released.txt), RuleLanguageSurfaceTest (cumba-corej-core),
     rules-src/LANGUAGE-LEVEL + RuleLanguageLevelTest (cumba-corej-rules). -->

The rule language has a **level**: one integer that says which language a corpus was written for.
An authoring tool compares it to the engine it runs on and can then say *"this branch was gated
against engine language level N; this instance runs level M"* — which is the only honest sentence
available, because the engine and the corpus both carry the same development version and their
artifact versions say nothing.

The level is **declared and surface-guarded**, not measured per rule. It is not a feature flag:
a rule does not say which level it needs, and the engine does not read the level at run time.

## Where it lives

| side | what | pinned by |
|---|---|---|
| engine (`cumba-corej-core`) | `RuleLanguage.LEVEL` and the golden `language-surface.txt`: the level, then a canonical listing of the **language surface** — every registered function with its parameters; the metadata accessors with their scope, levels, result type, default level and keywords; the operators, the keywords (read in any letter case) and the literal forms; the comparison markers; the built-in operands; the retired call names, and the metadata aliases retired in expressions with their accessor spellings; the literal-only parameters with their vocabularies and the enumerated parameter values; the sort-key descriptors (`asc` / `desc`, a bare column's direction, `nulls=`) and which readers take one key or read it by keyword only; the keyed result types; the bound keys of the rule model; the authored enum values | `RuleLanguageSurfaceTest` — the header must equal `LEVEL` **and** the listing must equal the live surface |
| engine (`cumba-corej-core`) | `RuleLanguage.RELEASED_LEVEL` and `language-surface-released.txt`: the level and the listing **as last released** (level 7: OSS engine `v0.8.0`, corpus `v0.7.0`, 2026-10-28) — only a release commit changes them | `RuleLanguageSurfaceTest` — `LEVEL` must be `RELEASED_LEVEL` while the live listing equals the released one, and `RELEASED_LEVEL + 1` once it differs |
| corpus (`cumba-corej-rules`) | `rules-src/LANGUAGE-LEVEL` | `RuleLanguageLevelTest` — must equal the engine's `LEVEL` |

## Why not just compare two numbers

An equality test alone catches bumping one side only. The likely failure is the other one: a
function or a key is added and **neither** side is bumped — the numbers still agree, and the
corpus silently claims a language it was never gated against. So the engine ties its level to the
measured surface: a surface change makes the golden comparison red, and the regenerator
**refuses** to write a listing unless the level is the one the release binding below demands.
"Regenerate the golden" cannot be the way to make a surface change green.

## The level is bound to releases

The first change to the surface after a released level N raises the level to **N + 1**, and it
**stays** there until the next release (owner, 2026-10-26) — one raise per release, however many
changes the cycle makes. The engine records N as `RuleLanguage.RELEASED_LEVEL` and the released
listing as `language-surface-released.txt`, and the guard derives the one level the live surface
allows:

| live listing | required `LEVEL` |
|---|---|
| equals the released one | `RELEASED_LEVEL` |
| differs from it | `RELEASED_LEVEL + 1` |

So a surface change left at the released level is red, a second raise inside one cycle is red, and
a raise without a change is red too.

## When you change the language

1. Change the engine — anything the listing shows (a function, a parameter, an accessor, an
   operator or keyword, a built-in operand, a retired name, a parameter's vocabulary, a sort-key
   rule, a bound key, an authored enum value).
2. If `RuleLanguage.LEVEL` still equals `RELEASED_LEVEL`, raise it by one — and raise
   `rules-src/LANGUAGE-LEVEL` to the same number in **both** corpus twins, in the same round,
   together with the rules that use the new feature. If it is already `RELEASED_LEVEL + 1`, the
   cycle has raised it; leave both numbers alone.
3. Regenerate the golden: `-Dcorej.languageSurface.regenerate=true` on `RuleLanguageSurfaceTest`.
   The regenerator refuses while the level breaks the binding, and its message names the level
   to set; review the diff of the listing.

A rename or a removal is a surface change too. A change that does not move the listing — a bug fix
inside a function, a message, a lint — is not, and needs no raise.

## At a release

The release commit sets `RELEASED_LEVEL = LEVEL` and copies `language-surface.txt` over
`language-surface-released.txt` (both engine twins). From then on the guard holds `LEVEL` at the
released number until the next surface change raises it by one.

## Level 8 — not yet released

Level 8 is the level after the released level 7; it stays 8 until the next release. What it adds,
read from the listing's difference to the released one (`language-surface.txt` against
`language-surface-released.txt`):

| addition | where |
|---|---|
| a **numeric sort key** `num(COL)`: the five `by=` slots are typed `list<sort-key>` (a column reference, a descriptor, or `num(COL)`) | [`num`](functions.md#num), [`is_last_in_group`](functions.md#is_last_in_group), [`sequence`](functions.md#sequence), [`is_sorted_by`](functions.md#is_sorted_by), [`has_next_corresponding_record`](functions.md#has_next_corresponding_record), [`empty_within_except_last_row`](functions.md#empty_within_except_last_row) |
| `put(x, format)` and `putn(x, format)`: one printf conversion, root locale | [`put`](functions.md#put), [`putn`](functions.md#putn) |
| the DEFINE accessor `var_vlm_origin_types_unexplained`: the origins of value-level entries with neither a method nor a comment | [`var_vlm_origin_types_unexplained`](functions.md#var_vlm_origin_types_unexplained) |
| `is_increasing_by_date(key, date=, group=, filter=, keep_missings=)` | [`is_increasing_by_date`](functions.md#is_increasing_by_date) |
| `relation="same_or_next_day"` on `has_next_corresponding_record` | [`has_next_corresponding_record`](functions.md#has_next_corresponding_record) |
| the scope key `Scenarios` (`SCOPE` gains `Scenarios`; its entries take `Domain` and `Scenario`): the CDASHIG scenario a dataset was collected in | [`Scenarios`](../authoring/scope.md#scenarios) |
| the scope key `Within` under `Subclasses` (`SUBCLASS_SCOPE` gains `Within`): data-structure tokens that restrict `Include` / `Exclude` to the datasets of a listed structure | [`Within`](../authoring/scope.md#within--a-subclass-condition-for-some-structures-only) |
| `codetable_terms(codetable=, key=, role=)`: per record, the terms a user-seeded CDISC codetable pairs with the record's key column(s), from the edition in force for the bound CT; `codetable=` (the 16 codetable ids, `CV` to `VS`) and `role=` (`"result"`, `"unit"`) are closed literal vocabularies, or `codetable=ds_domain()` under a finite `Scope.Domains.Include` of codetable ids (rule round 2026-11-SA) | [`codetable_terms`](functions.md#codetable_terms) |
| `reference_terms(list=)`: the codes of a reference list the metadata store ships — `ISO3166-1-ALPHA3`, the ISO 3166-1 alpha-3 country code elements (from Unicode CLDR, codes only); `list=` a closed literal vocabulary; not CDISC CT, one shipped edition | [`reference_terms`](functions.md#reference_terms) |
| `instrument=` on `ct_class_terms`: the record's `--CAT` column, so each row reads its own instrument's lists; only with `ct_role="Test Code"` or `"Test Name"` | [`ct_class_terms`](functions.md#ct_class_terms) |
| `format=` on the date functions: read a CDASH **collected** value — `"DD-MON-YYYY"`, `"DD-MON-YYYY HH"`, `"DD-MON-YYYY HH:MM"` or `"DD-MON-YYYY HH:MM:SS"` on `date` and the three `is_…_date` tests, `"HH"`, `"HH:MM"` or `"HH:MM:SS"` on `time` | [collected dates](functions.md#collected-dates): [`date`](functions.md#date), [`time`](functions.md#time), [`is_valid_date`](functions.md#is_valid_date), [`is_complete_date`](functions.md#is_complete_date), [`is_partial_date`](functions.md#is_partial_date) |
| `date_from_parts(year, month, day)`: a date collected in three fields as one ISO text, a blank part omitted, never imputed | [`date_from_parts`](functions.md#date_from_parts) |
| `core=` on `get_column_order_from_library`: only the IG's fields of those core values, a literal list (`Req` / `Exp` / `Perm`, `HR` / `R/C` / `O`) | [`get_column_order_from_library`](functions.md#get_column_order_from_library) |
| `model_qualifier_label(name)` and its reverse `model_qualifier_name(label)`: the SDTM model label of an Events or Interventions qualifier a Findings About record borrows, per row | [`model_qualifier_label`](functions.md#model_qualifier_label), [`model_qualifier_name`](functions.md#model_qualifier_name) |
| `library_domain=` on `get_column_order_from_library`: the Library field list of the named domain (an Associated Persons dataset's parallel subject domain), a dataset-level string | [`get_column_order_from_library`](functions.md#get_column_order_from_library) |
| `referenced_library_variables(name, core=)`: per row, the bound IG's variables (of those cores) of the dataset the row's value names | [`referenced_library_variables`](functions.md#referenced_library_variables) |
| `cdash_model_roots(class=)` and `cdash_model_timing_fields()`: the CDASH Model the CDASHIG is built on — a class's root variables, the timing fields with the dataset's prefix; a CDASHIG run only | [`cdash_model_roots`](functions.md#cdash_model_roots), [`cdash_model_timing_fields`](functions.md#cdash_model_timing_fields) |
| the `DEFINE` accessor `ds_is_nonstandard`: whether the dataset's Define-XML 2.1 `ItemGroupDef` declares it non-standard (`def:IsNonStandard`) or names its standard (`def:StandardOID`); a define without `def:Standards` (2.0) SKIPs the rule | [`ds_is_nonstandard`](functions.md#ds_is_nonstandard) |
| `define_variable_term_code([name])`: per record, the NCI C-code of the record's value through the variable's Define-XML codelist — the term's `nci:ExtCodeID` alias, else the bound CT codelist the define codelist's alias names | [`define_variable_term_code`](functions.md#define_variable_term_code) |
| `pk_normalization(code)` and `pk_unit_terms(normalization=)`: a PK parameter's normalization class (`none`, `dose`, `weight`, `other`) from the bound CT's PKPARM test name, per row, and the union of the bound CT's PK unit codelists of a class | [`pk_normalization`](functions.md#pk_normalization), [`pk_unit_terms`](functions.md#pk_unit_terms) |
| `collected_date_convention(part)`: the study's collected-date convention as the run declares it — the month names or the layouts — a run that declares none of that part SKIPs the rule | [`collected_date_convention`](functions.md#collected_date_convention) |
| `returntype="extensible"` on `codelist_terms` (with `level="codelist"`): whether the named codelists are extensible, `["true"]` / `["false"]`, a codelist the bound CT does not hold SKIPs | [`codelist_terms`](functions.md#codelist_terms) |
| the `LIBRARY` accessors `var_codelist_term_synonyms` and `var_codelist_term_pref_terms`: every CDISC synonym, and every NCI preferred term, of the terms of the codelist the Library binds to the variable, as a list | [`var_codelist_term_synonyms`](functions.md#var_codelist_term_synonyms), [`var_codelist_term_pref_terms`](functions.md#var_codelist_term_pref_terms) |

Two changes of the same cycle do not move the listing, so they raise nothing, though an author
meets them: the **sort-key-list binding** (`$order: [asc(USUBJID), asc(num(VISITNUMC))]`, legal only
in a `by=` slot — [Bindings](../authoring/bindings.md)), a new binding form over keys the listing
already shows; and the **single-value fold** (a column holding one value on every record decides
its leaf once — [absent columns](../semantics/absent-columns.md#both-folds-are-opt-in-message_folded)),
an evaluation shortcut that moves no finding. Nor does the **operand classification** of
2026-11-05: the built-in registry decides first and an upper-case name holding an underscore
(`INTP_EGORRES`) is a plain column ([expression syntax](expression-syntax.md)) — a change in which
names load, not in the surface, so the level stays 8.

---

**Next:** the [function reference](functions.md) is the part of the surface authors meet most.
