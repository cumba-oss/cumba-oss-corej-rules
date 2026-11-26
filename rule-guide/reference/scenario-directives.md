# Scenario directives

<!-- Grounded: the engine's scenario parser, RuleTestCdt (cumba-corej-ruletest): the directive set is
     RuleTestCdt.DIRECTIVES plus RuleTestCdt.SHEBANG, each syntax line and constraint is the parser's
     own check, and the format spec src/test/resources/net/cumba/corej/core/ruletestsuites/README-CDT.md.
     ScenarioDirectiveReferenceTest holds this page's headings to the engine's set and parses every
     Example block below as a scenario. The rule editor reads this page for its directive completion and
     hover help (DirectiveHelp). -->

Every directive a [scenario](../testing/scenarios.md) can carry, one section each: the syntax, what
it does, the constraints the parser enforces, and a scenario that uses it. The
[Scenarios](../testing/scenarios.md) page explains *when* to reach for each; this page is the
lookup.

## How to read this page

A scenario is a `.cdt` file: the `#!RuleTest` line, then the **prelude** — one directive per line —
then the `dataset` blocks. A directive is `#` followed **immediately** by its keyword (`#test`); a
line that starts `# ` (a hash and a space) or is a lone `#` is a comment and may sit anywhere in the
prelude. The prelude ends at the first line that does not start with `#`; a blank line does not end
it.

- **Values** are separated by spaces. A value holding a space is written in double quotes
  (`#note "two words"`); inside the quotes a backslash escapes the next character (`\"`).
- **`<NAME>`** in a syntax line is a value you supply, `[…]` is optional, `…` repeats, and `a|b`
  is a choice.
- **Once** means the parser refuses a second line of the same directive; **repeatable** means
  several lines add up.
- An unknown keyword is a load error that lists every directive on this page. `#setup` and
  `#teardown` are reserved and refused.

## The file

### #!RuleTest

`#!RuleTest`

The first non-empty line of every scenario: it marks the file as a rule test rather than a plain
data table. Blank lines (and a byte-order mark) before it are allowed; anything else is not.

**Constraints** Exactly this spelling, on a line of its own.

**Example**

```
#!RuleTest
#test CDISC-XX0001 expect=noViolation domain=AE
dataset AE
col AETERM
---
HEADACHE
```

### #test

`#test <CORE-ID> expect=violation|noViolation|skipped|executionError domain=<DATASET>`

Names the rule under test by its `Core.Id`, the verdict the scenario expects, and the primary
dataset the rule is judged on. Required, once. The four verdicts are explained in
[the four verdicts](../testing/scenarios.md#the-four-verdicts).

**Constraints**

- The rule id is the one value without an `=` (written first by convention; a second such value is
  refused); `expect=` and `domain=` are the only keys, both required.
- The verdict is matched without regard to case; `expect=error` is refused (see
  [one word on ERROR](../testing/scenarios.md#one-word-on-error)).
- `domain=` must name a `dataset` block of the file (without regard to case).

**Example**

```
#!RuleTest
#test CDISC-XX0001 expect=violation domain=AE
dataset AE
col AETERM
---
HEADACHE
```

## Describing the scenario

### #note

`#note "<text>"`

A sentence saying what the scenario is for — which row proves what. Once. Several unquoted words
are joined with single spaces, but quote the text: it is one value.

**Example**

```
#!RuleTest
#test CDISC-XX0001 expect=noViolation domain=AE
#note "Row 1 carries a term, so the rule stays quiet."
dataset AE
col AETERM
---
HEADACHE
```

## Asserting the outcome

### #expectViolationCount

`#expectViolationCount <N>`

The rule must fire exactly `N` times. Once. See
[sharpening the assertion](../testing/scenarios.md#sharpening-the-assertion).

**Constraints**

- `N` is a whole number, 0 or more.
- `N` above 0 requires `expect=violation`; `0` requires `expect=noViolation` and forbids
  `#expectViolationAt`.
- With `#expectViolationAt` lines, `N` must equal their number.

**Example**

```
#!RuleTest
#test CDISC-XX0001 expect=violation domain=AE
#expectViolationCount 2
dataset AE
col AETERM
---
HEADACHE
NAUSEA
```

### #expectViolationAt

`#expectViolationAt [row=<N>] [severity=<LEVEL>] [nameOnly=<COLUMN> …] [<COLUMN>=<value> …]`

Pins one place the rule fires. Repeatable: with one or more lines the fired places must be exactly
the declared ones, none missing and none extra.

**Constraints**

- Requires `expect=violation`, and at least one of `row=`, `severity=`, `nameOnly=` or a
  `<COLUMN>=<value>` pin.
- `row=` is the 1-based data row (the *N*th line under `---`); use it only for a record-level rule.
- `severity=` is the [check level](../authoring/the-check.md#the-severity-ladder) the violation
  fired at: `REJECT`, `ERROR`, `WARNING` or `INFO`, without regard to case.
- `nameOnly=<COLUMN>` (one column per value, repeatable) pins that the violation lists the column
  by name without a value, as a dataset-level or variable-level finding does.
- `row`, `severity` and `nameOnly` are reserved keys, never column pins. A column may be pinned
  once per line: a second pin (by value or by `nameOnly=`) is refused. A numeric pin compares
  numerically (`AESEQ=1` matches `1.0`).

**Example**

```
#!RuleTest
#test CDISC-XX0001 expect=violation domain=AE
#expectViolationAt row=2 severity=ERROR AETERM=NAUSEA
dataset AE
col AETERM
---
HEADACHE
NAUSEA
```

### #expect-execution-error

`#expect-execution-error "<text>"`

The engine's error message must contain `<text>`: it pins *why* the rule could not run. Once.

**Constraints** Requires `expect=executionError`; exactly one (quoted) value.

**Example**

```
#!RuleTest
#test CDISC-XX0001 expect=executionError domain=AE
#expect-execution-error "Cardinality"
dataset AE
col AETERM
---
HEADACHE
```

### #expect-skip-reason

`#expect-skip-reason "<text>"`

The reason the engine gives for not running the rule (or the scope gate's mismatch) must contain
`<text>`: it pins *which* requirement a skipped scenario withholds. Once.

**Constraints** Requires `expect=skipped`; exactly one (quoted) value; not together with
`#expect-abort`.

**Example**

```
#!RuleTest
#test CDISC-XX0001 expect=skipped domain=AE
#expect-skip-reason "AESTDTC"
dataset AE
col AETERM
---
HEADACHE
```

## Supplying metadata

What each channel gives the rule is in
[supplying metadata](../testing/scenarios.md#supplying-metadata).

### #library

`#library <kind> <value> …`

Inline CDISC Library metadata, synthetic and written into the scenario. Repeatable: each line adds
one fact. Sidecars from `#library-include` are read first and an inline line replaces a sidecar's
entry with the same key, whatever the line order.

**Kinds** `standard=<id> version=<id>` (the one key=value form); `required-variables`,
`expected-variables`, `column-order`, `model-column-order` `<DOMAIN> <VARIABLE> …`;
`required-variables-for-structure "<STRUCTURE>" <VARIABLE> …`; `custom-domain`,
`standard-domains` `<DOMAIN> …`; `standard-variable-names <NAME> …`; `dataset-class <DOMAIN>
<CLASS>`; `domain-variables`, `model-variables` `<DOMAIN> <NAME>:<ROLE> …`;
`model-class-variables <CLASS> <NAME>:<ROLE> …`; `model-qualifier-label <NAME> "<LABEL>"`;
`codelist-terms <CODELIST> <TERM> …`; `codelist-term-ccodes <CODELIST> <TERM>=<C-code> …`;
`codelist-term-synonyms <CODELIST> <TERM> <SYNONYM> …` (one line per term);
`codelist-term-mappings <CODELIST> <TERM>=<VALUE> …`; `codelist-meta <CODELIST> ccode=<C-code>
pref="<preferred term>"`; `codelist-extensible <CODELIST> true|false`; `codelist-attributes
<PACKAGE> "<ATTRIBUTE>" <VALUE> …`; `codelist-codes <DOMAIN> <VARIABLE> <TERM>=<C-code> …`;
`published-ct-packages <PACKAGE> …`; `variable-metadata <DOMAIN> <VARIABLE> <key>=<value> …`;
`dataset-metadata <DOMAIN> <key>=<value> …`.

**Constraints** Not together with `#library-ref`: a scenario tests either the synthetic metadata
or the real library, never a blend.

**Example**

```
#!RuleTest
#test CDISC-XX0001 expect=violation domain=AE
#library standard=sdtmig version=3-4
#library required-variables AE AETERM AEDECOD
dataset AE
col AETERM
---
HEADACHE
```

### #library-include

`#library-include <file.yaml>`

The same synthetic metadata as `#library`, read from a YAML sidecar file beside the scenario.
Repeatable; sidecars are read in line order, before the inline `#library` lines.

**Constraints** Exactly one file name; it is resolved in the scenario's own directory (no `..`, no
absolute path, no link). Not together with `#library-ref`.

**Example**

```
#!RuleTest
#test CDISC-XX0001 expect=violation domain=AE
#library-include CDISC-XX0001-library.yaml
dataset AE
col AETERM
---
HEADACHE
```

### #library-ref

`#library-ref standard=<id> version=<id> [ct=<package> …] [product=<adam-product> …] [substandard=<leg>] [companion=none]`

Runs the scenario against the **real** CDISC Library metadata of the standard, as our metadata
store holds it. The keys may be spread over several lines; they add up to one reference.

**Constraints**

- `standard=` and `version=` are required; the keys are `standard`, `version`, `ct`, `product`,
  `substandard` and `companion` only.
- `ct=` binds a CT package (repeatable).
- `product=` adds an extra ADaM metadata product after the IG (`adam/<id>`, `tig/<version>/adam`,
  or a bare id starting `adam`); only on an ADaM reference, never the primary product, never twice.
- `substandard=` is required on `standard=tig` and names its leg (`sdtm`, `send`, `cdash` or
  `adam`); on any other standard it is refused.
- `companion=none` opts out of the host's declared companion product; it is the only value.
- Not together with `#library` / `#library-include`.

**Example**

```
#!RuleTest
#test CDISC-XX0001 expect=violation domain=AE
#library-ref standard=sdtmig version=3-4 ct=sdtmct-2026-03-27
dataset AE
col AETERM
---
HEADACHE
```

### #codetable

`#codetable <ID> edition=<yyyy-MM-dd> domain=<DOMAIN> key=<VARIABLE>[,<VARIABLE>…] value=<value>[,<value>…] codelist=<C-code> terms=<term>[,<term>…]|* [role=result|unit|unclassified]`

One CDISC codetable pairing, served to
[`codetable_terms`](functions.md#codetable_terms). Repeatable: the lines replace the store's
codetables for the scenario, and without any line the store has none. The details, and how the
edition in force is chosen, are in [codetables](../testing/scenarios.md#codetables).

**Constraints**

- Requires `#library-ref` (an inline `#library` serves no codetables).
- `<ID>` is one of `CV DD EG GF GI IG MK ONCOLOGY RE RP SC SR SS TS UR VS`; `value=` has one value
  per `key=` variable, in the same order; `terms=*` is the whole codelist of the bound CT.
- A list holding a space is quoted as a whole.

**Example**

```
#!RuleTest
#test CDISC-XX0001 expect=violation domain=DD
#library-ref standard=sdtmig version=3-4 ct=sdtmct-2026-03-27
#codetable DD edition=2023-06-30 domain=DD key=DDTESTCD value=XXTEST2 codelist=C66742 terms=N,U,Y
dataset DD
col DDTESTCD
---
XXTEST2
```

### #define

`#define <kind> <value> …`

Inline synthetic Define-XML metadata, with the same kinds, grammar and merge order as `#library`
(sidecars from `#define-include` first, inline lines replace them per key). Repeatable. The define
and library channels are independent, so it combines with `#library`, `#library-include` or
`#library-ref`.

**Constraints** Not together with `#define-xml`. `codelist-term-synonyms` is library metadata only
and is refused here.

**Example**

```
#!RuleTest
#test CDISC-XX0001 expect=violation domain=AE
#define variable-metadata AE AETERM label="Reported Term for the Adverse Event"
dataset AE
col AETERM
---
HEADACHE
```

### #define-include

`#define-include <file.yaml>`

The same synthetic Define-XML metadata as `#define`, read from a YAML sidecar file beside the
scenario. Repeatable.

**Constraints** Exactly one file name, resolved in the scenario's own directory. Not together with
`#define-xml`.

**Example**

```
#!RuleTest
#test CDISC-XX0001 expect=violation domain=AE
#define-include CDISC-XX0001-define.yaml
dataset AE
col AETERM
---
HEADACHE
```

### #define-xml

`#define-xml <file.xml>`

Runs the scenario against a **real** Define-XML file beside it; it serves the `define_*` and the
value-level `define_vlm_*` functions. Once. A dataset the file assigns to a domain
(`ItemGroupDef Domain=`) is scoped and run under that domain, as in a study run. A file that
cannot be read fails the scenario (`SIDECAR`), whatever its `expect=`.

**Constraints** Exactly one file name. Not together with `#define` / `#define-include`.

**Example**

```
#!RuleTest
#test CDISC-XX0001 expect=violation domain=AE
#define-xml CDISC-XX0001-define.xml
dataset AE
col AETERM
---
HEADACHE
```

### #dictionaries

`#dictionaries dummy`

Runs the scenario with the checked-in dummy external-dictionary bundle, for a rule that reads an
external dictionary: a small stand-in, never the licensed dictionaries themselves. Without it no
dictionary is supplied, and a rule that needs one is skipped. Once.

**Constraints** `dummy` is the only value.

**Example**

```
#!RuleTest
#test CDISC-XX0001 expect=violation domain=AE
#dictionaries dummy
dataset AE
col AEDECOD
---
HEADACHE
```

## The run

### #runLevel

`#runLevel <LEVEL>`

The run's severity threshold: the weakest [check level](../authoring/the-check.md#the-severity-ladder)
the scenario evaluates, as a validation run's severity setting does. Once. Without it the scenario
runs at the default, `Warning`.

**Constraints** `Reject`, `Error`, `Warning` or `Info`, without regard to case.

**Example**

```
#!RuleTest
#test CDISC-XX0001 expect=violation domain=AE
#runLevel Info
dataset AE
col AETERM
---
HEADACHE
```

### #use-case

`#use-case <CODE>`

The run's use case, one code (`INDH`, `NONCLIN`, `PROD`, …), as a validation run declares it. A
rule whose `Scope.Use_Case` names only other codes is out of scope, so the scenario expects
`skipped`. Without it the run names no use case and every rule applies. Once.

**Constraints** Exactly one code, no comma: a run has one use case, though a rule may list several.

**Example**

```
#!RuleTest
#test CDISC-XX0001 expect=violation domain=AE
#use-case INDH
dataset AE
col AETERM
---
HEADACHE
```

### #collected-dates

`#collected-dates [month-names=<12 names>] [layout=<layout>] [day=<tokens>] [month=<tokens>] [year=<tokens>]`

The study's collected-date convention for the scenario's run, as a validation run declares it:
`month-names=` one table of twelve names, January first (repeat the key for a second language);
`layout=` one collected layout such as `DD.MM.YYYY` (repeatable); `day=` / `month=` / `year=` that
part's unknown-part tokens, comma separated (empty declares none). Without it the run is
undeclared, and a rule that reads
[`collected_date_convention`](functions.md#collected_date_convention) is skipped. Once.

**Constraints** At least one key; a declaration the engine refuses (eleven names, a name naming
two months, a layout outside the vocabulary) is the scenario's load error, in the engine's words.

**Example**

```
#!RuleTest
#test CDISC-XX0001 expect=violation domain=AE
#collected-dates layout=DD.MM.YYYY
dataset AE
col AESTDAT
---
01.02.2024
```

### #reported-absent

`#reported-absent <DATASET> …`

Datasets that are **absent and whose absence the run reports**: a rule that reads one of them is
silenced (skipped, or its reading branch dropped), while a rule that does not read it still runs.
Once.

**Constraints**

- At least one name; names are upper-cased and may not repeat.
- A listed dataset may not be one the scenario supplies — exactly, or as a split domain (`LBCH` +
  `LBHE` supply `LB`) or a split supplemental family.
- Every name must be one the family's bare presence rules report (a rule whose whole check is
  `not ds_exists("<DATASET>")`); the suite fails a scenario listing any other.

**Example**

```
#!RuleTest
#test CDISC-XX0001 expect=violation domain=AE
#reported-absent TS
dataset AE
col AETERM
---
HEADACHE
```

### #absent

`#absent <DATASET> …`

Datasets the rule's scope names (`Scope.Domains.Include`) and **the study lacks**. The scenario is
judged on the engine's **absence record**, the *Skipped Rules* entry a run writes for each
explicitly named dataset it does not hold, and never on the `domain=` dataset's scope text: it
passes only if every listed name has an entry and the `#expect-skip-reason` text occurs in
**each** entry's reason (a substring match). An entry's reason reads `dataset <DATASET> is not in
the study; Scope.Domains.Include <the rule's Include list> names it`. Once.

**Constraints**

- Requires `expect=skipped` and `#expect-skip-reason`.
- At least one name; names are upper-cased and may not repeat.
- A listed dataset may not be a `dataset` block of the scenario.
- The `domain=` dataset must be **outside** the rule's scope, so the rule never runs on it, as in
  production; a `domain=` dataset the rule runs on fails the scenario.
- Only an explicit name in `Include` is recorded: not `ALL`, a `--` wildcard or a class, and not a
  name the rule's `Exclude` also matches. A dataset the study holds as a split (`QS1` + `QS2` for
  `QS`) or as a reference dataset is present, so it gets no entry.

**Example**

```
#!RuleTest
#absent EX
#test CDISC-XX0001 expect=skipped domain=DM
#expect-skip-reason "dataset EX is not in the study"
dataset DM
col USUBJID
---
S1-001
```

## Run-level CT selection

These directives describe a whole validation run's controlled-terminology selection, for the
scenarios that test it. A per-rule scenario ignores `#ct-packages` and `#run-product`.

### #ct-packages

`#ct-packages <package> …`

The run's **CT Packages** field: the CT packages the user named. Without it the field is blank.
Once.

**Constraints** At least one package id; `none` is not a value here (omit the directive for a
blank field).

**Example**

```
#!RuleTest
#test CDISC-XX0001 expect=violation domain=AE
#ct-packages sdtmct-2023-12-15
dataset AE
col AETERM
---
HEADACHE
```

### #ct-available

`#ct-available none|<package> …`

The CT packages the run's metadata store holds. Without it, every package the CT Packages field
and the define name is taken as held. Once.

**Constraints** `none` stands alone. A run-level scenario carrying a Trial Summary (`TS`) dataset
must declare it.

**Example**

```
#!RuleTest
#test CDISC-XX0001 expect=violation domain=AE
#ct-available none
dataset AE
col AETERM
---
HEADACHE
```

### #run-product

`#run-product <group>/<version>[/<leg>]`

The metadata product the run validates against, such as `sendig/3-1-1`, `adam/adamig-1-3` or
`tig/1-0/sdtm`; it sets the run's rule package and CT roots. Without it the run uses
`sdtmig/3-4`. Once.

**Constraints** Exactly one product key, written lower-case (a leading `standards/` is dropped). For a
TIG product, write its leg (`tig/<version>/<leg>`): the parser checks it only when the scenario also
carries a TIG `#library-ref`, and then the two legs must agree.

**Example**

```
#!RuleTest
#test CDISC-XX0001 expect=violation domain=AE
#run-product sdtmig/3-4
dataset AE
col AETERM
---
HEADACHE
```

### #expect-abort

`#expect-abort "<text>"`

The run must **abort** before any rule runs, with a message containing `<text>`. Once.

**Constraints** Requires `expect=skipped` (no rule runs); not together with `#expect-skip-reason`
or `#expect-ct-mismatch`.

**Example**

```
#!RuleTest
#test CDISC-XX0001 expect=skipped domain=AE
#expect-abort "sdtmct-2023-12-15"
dataset AE
col AETERM
---
HEADACHE
```

### #expect-ct-mismatch

`#expect-ct-mismatch "<text>"`

The completed run must carry a note that the CT the define declares and the CT the run used
disagree, containing `<text>`. Once.

**Constraints** Exactly one (quoted) value; not together with `#expect-abort`.

**Example**

```
#!RuleTest
#test CDISC-XX0001 expect=violation domain=AE
#expect-ct-mismatch "define declares sdtmct-2023-12-15"
dataset AE
col AETERM
---
HEADACHE
```

---

**Back to:** [Scenarios](../testing/scenarios.md) — when to reach for each directive.
