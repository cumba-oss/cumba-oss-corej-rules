# `.cdt` — CDISC Data Table Test Format

A compact, human-readable text format for defining test input tables used in
CDISC rule tests. Designed to be self-contained (metadata + data in one file),
diff-friendly, and minimal (only required fields need to be specified).

## Purpose

Before this format, test data was defined in Java code via `TestDataTable`
with `virtualTable(...)` + `setValue(row, col, value)` calls scattered
across dozens of lines. This made tests hard to review: you had to trace
each cell assignment individually to understand the data shape.

`.cdt` files put the test data where a reviewer can see it all at once — one
row per line, columns aligned, metadata at the top.

### Before

```java
@Test
void CDISC_AD0117_invalid() {
    var table = virtualTable("ADLBC", 3, "PARAMCD", "ATPT", "ATPTN");
    table.setValue(0, "PARAMCD", "HEIGHT");
    table.setValue(0, "ATPTN", "1");
    table.setValue(0, "ATPT", "Baseline");
    table.setValue(1, "PARAMCD", "HEIGHT");
    table.setValue(1, "ATPTN", "1");
    table.setValue(1, "ATPT", "Different Label");
    table.setValue(2, "PARAMCD", "HEIGHT");
    table.setValue(2, "ATPTN", "2");
    table.setValue(2, "ATPT", "Week 2");
    assertViolation("CDISC-AD0117", table, "ADLBC");
}
```

### After

Java:

```java
@Test
void CDISC_AD0117_invalid() {
    assertViolationCdt("CDISC-AD0117", "CDISC-AD0117/CDISC-AD0117-invalid-ADLBC.cdt");
}
```

`CDISC-AD0117/CDISC-AD0117-invalid-ADLBC.cdt`:

```
# CDISC-AD0117 invalid: within HEIGHT, ATPTN=1 maps to two different ATPT values.
dataset ADLBC class=BDS

col PARAMCD type=Char label="Parameter Code"
col ATPTN   type=Char label="Planned Time Point Number"
col ATPT    type=Char label="Planned Time Point Name"
---
HEIGHT | 1 | Baseline
HEIGHT | 1 | Different Label
HEIGHT | 2 | Week 2
```

## Format

```
# Comments start with '#' and may appear anywhere. Blank lines are allowed.

# 1. Dataset header — required, first non-comment non-blank line
dataset NAME [key=value ...]

# 2. Column definitions — one per line, in declared order
col NAME [key=value ...]
col NAME [key=value ...]
...

# 3. Section separator — required between metadata and data
---

# 4. Data rows — pipe-delimited, columns in declaration order
VALUE | VALUE | VALUE
VALUE | VALUE | VALUE
```

### Dataset header

Required first non-comment line. Grammar:

```
dataset <name> [class=<class>] [structure=<structure>] [subclass=<subclass>] [cdash_scenario="<scenario>"] [label="<label>"] [uri=<uri>] [<other-key>=<value>]
```

- **`<name>`** (required): the dataset name (e.g. `ADLBC`, `ADSL`, `DM`)
- **`class=<class>`** (optional): ADaM class, supports these shortcuts:

  | Shortcut | Expands to |
  |----------|-----------|
  | `ADSL` | `SUBJECT LEVEL ANALYSIS DATASET` |
  | `BDS` | `BASIC DATA STRUCTURE` |
  | `OCCDS` | `OCCURRENCE DATA STRUCTURE` |
  | `MD-BDS` | `MEDICAL DEVICE BASIC DATA STRUCTURE` |
  | `MD-OCCDS` | `MEDICAL DEVICE OCCURRENCE DATA STRUCTURE` |

  Full class names are also accepted. Use quotes for values containing spaces:
  `class="DEVICE LEVEL ANALYSIS DATASET"`.
- **`structure=<structure>`** / **`subclass=<subclass>`** (optional): the two ADaM scope
  axes, declared explicitly. See [ADaM structure / subclass](#adam-structure--subclass)
  below.
- **`cdash_scenario="<scenario>"`** (optional): the CDASHIG scenario the dataset was collected
  in, for the `Scope.Scenarios` axis. See [CDASHIG scenario](#cdashig-scenario-cdash_scenario)
  below.
- **`label=<label>`** (optional): dataset label; use quotes if it contains spaces
- **`uri=<uri>`** (optional): the dataset's **source location**. See
  [Source URI](#source-uri-uri) below.
- **Other keys**: silently stored as table-level metadata (forward compat)

#### Source URI (`uri=`)

`extract_metadata("dataset_location")` / `("filename")` do **not** read the
table-metadata map — they read the table's URI
(`ScalarMetadataFunctions.extractMetadata` → `fileNameFromUri(meta.getTableURI())`,
last path segment, percent-decoded, original casing). A `.cdt` table is built by
`OverlayDataTable.empty(...)`, which sets name / label / row count and nothing
else, so without `uri=` that accessor is `null` on every scenario and a file-name
rule (`CDISC-SEND-0277`) can never fire. `uri=` supplies it:

```
dataset BW class=FINDINGS label="Body Weight" uri=file:///study/send/BW.xpt
```

- the value must be a syntactically valid URI — a malformed one is a parse error
  naming the dataset, never a silently dropped attribute;
- it is **also** kept in the table-metadata map, so a scenario round-trips
  through `CdtWriter` unchanged;
- `dataset_size` is a *different* channel: that one **is** an ordinary
  table-metadata key (`dataset_size=6000000000`), read through its own
  `dataset_size` arm (`meta.getMetaData("dataset_size")`).

Worked examples: `cdisc/CDISC-SEND-0277/*` (an uppercase basename fires, a
lowercase one does not, and a scenario with no `uri=` at all pins the
absent-URI silence).

#### Decode charset (`Encoding=`)

`extract_metadata("encoding")` / `("encoding_source")` read the table-metadata
keys `"Encoding"` / `"EncodingSource"` that every reader publishes: the charset
it decoded the dataset's text with, and whether the file declared it
(`DECLARED`), the format fixed it (`FORMAT`), a charset other than the reader's
default was chosen (`CONFIGURED`) or it is the reader's default or fallback
(`DEFAULT`). A `.cdt` file is UTF-8 by the format,
so a scenario reports `UTF-8` / `FORMAT` unless it declares otherwise — the way
to simulate, say, an XPT read as latin1:

```
dataset AE class=EVENTS Encoding=ISO-8859-1 EncodingSource=CONFIGURED
```

- a declared `Encoding=` wins, with the declared `EncodingSource=`, else
  `DECLARED`;
- an `EncodingSource=` without an `Encoding=` is dropped: the two keys are one
  unit;
- the scenario loader and the data browser's `.cdt` reader answer alike;
- `CdtWriter` never writes either key back (it skips every key with an
  upper-case first letter), so a hand-written `Encoding=` does not survive a
  save from the data browser.

#### ADaM structure / subclass

`Scope.Data_Structures` and `Scope.Subclasses` are normally **detected from the
fixture's columns** (`AdamDataStructureDetector` / `AdamSubclassDetector`): `PARAMCD`
/ `AVAL` say BASIC DATA STRUCTURE, a column ending in `TERM` / `TRT` / `DECOD` says
OCCURRENCE DATA STRUCTURE, `AETERM` / `AEDECOD` on an OCCDS dataset says ADVERSE
EVENT, and so on. A fixture that carries none of them is `ADAM OTHER` with no
subclass, and a structure- or subclass-scoped rule is simply out of scope for it —
detection is the default precisely so a fixture cannot satisfy such a rule by omission.

`structure=` / `subclass=` add the **declared** tier: the scenario's stand-in for a
Define-XML `def:Class` / `def:SubClass` declaration. Both carry shortcuts:

| `structure=` | Expands to |
|--------------|------------|
| `ADSL` | `SUBJECT LEVEL ANALYSIS DATASET` |
| `BDS` | `BASIC DATA STRUCTURE` |
| `OCCDS` | `OCCURRENCE DATA STRUCTURE` |
| `OTHER` | `ADAM OTHER` |

| `subclass=` | Expands to |
|-------------|------------|
| `AE` | `ADVERSE EVENT` |
| `TTE` | `TIME-TO-EVENT` |
| `MD-TTE` | `MEDICAL DEVICE TIME-TO-EVENT` |
| `NCA` | `NON-COMPARTMENTAL ANALYSIS` |
| `POPPK` | `POPULATION PHARMACOKINETIC ANALYSIS` |

Full token names are accepted too (quote values containing spaces:
`structure="OCCURRENCE DATA STRUCTURE"`).

**Precedence — the declaration WINS (Fix #154).** This is the engine's own rule
(`AdamDataStructureDetector.detect(name, columns, declaredClass, defineFirst)` and
`AdamSubclassDetector.resolve(...)`), and the scenario harness applies it verbatim at
both layers:

- by default (`corej.defineFirst=true` since Fix #154) a **recognised declaration
  overrides the columns**. So `structure=OCCDS` puts the rule in scope whether or not
  the fixture carries an OCCDS column — including on a fixture carrying `PARAMCD`,
  where the declaration beats the confident BDS detection, exactly as a contradicting
  `def:Class` now would;
- with **`-Dcorej.defineFirst=false`** the preference flips back to the pre-#154 order:
  the column heuristic decides and the declaration fills in only when the heuristic
  yields `ADAM OTHER` (structure) or no subclass;
- a value that is **not** one of the tokens above is not a data structure / subclass at
  all: it folds to nothing and the heuristic decides alone. It does not "declare a bogus
  structure" that the gate then rejects;
- when there is **no** declaration and the columns are silent, the subclass gate has one
  last, Java-only tier: a BDS dataset named `ADPPK*`/`ADPPT*`/`ADPOPPK*` is popPK and one
  named `ADNCA*` is NCA (`AdamSubclassDetector.detectByName`, Fix #154). It is strictly
  below the columns, so an `ADPPK`-named fixture carrying the NCA relative-time columns
  still detects NCA.

The declaration is honoured **end to end**: the scenario pre-gate
(`ScenarioScopeGate`, run by the rule-test harness's `ScenarioRunner`) and the
runtime gate inside `RuleRunner` (Fix
#117/#118/#119) read the same declared value, the latter through
`ScenarioDeclaredScopeProvider`, which the engine sees as an ordinary
`MetadataProvider`. Two consequences worth knowing:

- **a carrier block is mandatory.** The provider is installed in whichever slot
  `RuleRunner` consults for the declared tier — the `#define` / `#define-xml` provider
  when the scenario has one, otherwise the `#library` / `#library-ref` slot. A scenario
  that declares `structure=` / `subclass=` **and has neither block** is rejected with an
  authoring error, because there is nothing to decorate: every availability gate in the
  engine is a bare `provider != null` test (`library_available()` reads
  `ctx.getLibraryProvider() != null`, and the operand / function skips test the same
  reference), so occupying an empty slot would silently switch that level's self-skips
  off and a library-dependent rule would execute instead of reporting "no Library
  access". Add `#define standard=<std> version=<ver>` — the right carrier for a pure
  declaration, since the declared tier *is* the Define-XML `def:Class` / `def:SubClass`
  channel and the define slot is the one `RuleRunner` consults first — or a `#library …`
  block when the rule needs Library metadata anyway;
- the declaration applies to the scenario's **primary dataset only**; other datasets in
  the file keep whatever the wrapped provider says.

Worked examples: `cdisc/CDISC-AD0261/*-declared-scope.cdt`,
`*-undeclared-scope.cdt` and `*-declaration-wins-over-columns.cdt`, plus
`cdisc/CDISC-AD0887/*-declared-scope-no-control-column.cdt` (the circularity
case: a rule that tests for the absence of the column the heuristic keys on),
plus
`ScenarioDeclaredScopeProviderTest` for the `corej.defineFirst` half.

#### CDASHIG scenario (`cdash_scenario=`)

A rule carrying `Scope.Scenarios` runs only on a dataset **placed** in one of its scenarios
(`ScopeMatcher.describeScenarioMismatch`, `CdashPlacement`). `cdash_scenario=` is the scenario's
stand-in for the run's `--cdash-scenario NAME=DOMAIN:SCENARIO`: it rides on the table metadata key
`cdash_scenario` and **declares** the dataset's scenario, by the store's exact, case-sensitive name
(quote it — every scenario name has spaces):

```
dataset EG cdash_scenario="Central Reading with Investigator Assessment"
```

- **Precedence — the declaration WINS.** A declared dataset is in that scenario and in no other,
  whatever its columns say.
- **Without a declaration** the scenario is **inferred** when a `#library-ref` binds a CDASHIG:
  the dataset is placed when it carries every field of the scenario's distinguishing set (the
  fields no sibling scenario and no domain-level field has; a template field `[XXTESTCD]_YYY` is
  carried by one column matching `^[A-Z][A-Z0-9]{0,7}_YYY$`, a literal field such as `INTP_EGORRES`
  by its name, ignoring letter case). Otherwise the placement is unknown and
  the rule is out of scope.
- **Without a `#library-ref`** there is no roster: a declaration is taken at its word, an
  undeclared dataset is out of scope.
- **A name the `#library-ref` version's roster lacks** (a misspelling, a scenario of another
  version or domain) **fails the scenario** with code `SCENARIO`, whatever its `expect=` and
  whatever the rule's scope — a validation run aborts on such a `--cdash-scenario`. It is never
  read as "declared in another scenario".
- The axis is judged by the scenario pre-gate **after** the scenario's library is resolved
  (`ScenarioScopeGate.describeScenarioMismatch`, called by `ScenarioRunner`), so an out-of-scenario
  primary dataset passes only `expect=skipped`, exactly as for the other scope axes. A validation
  run judges the axis in `DatasetRuleResolver` from the same key, and a `LIBRARY` read on a placed
  dataset of a scenario-only domain answers from the scenario's field table in both.

### Column definitions

One `col` line per column, in the order the columns appear in data rows:

```
col <name> [type=<type>] [label="<label>"] [length=<int>] [format=<sasfmt>] [codelist=<name>]
```

- **`<name>`** (required): column name
- **`type=...`** (optional, default `Char`):

  | Type | Storage | Data format |
  |------|---------|-------------|
  | `Char` | String | Any text |
  | `Num` | Double | Integer or decimal: `3.5`, `100`, `0` |
  | `Date` | Double (SAS days since 1960-01-01) | ISO `YYYY-MM-DD` |
  | `Time` | Double (seconds since midnight) | ISO `HH:MM:SS` |
  | `DateTime` | Double (SAS seconds since 1960-01-01) | ISO `YYYY-MM-DDTHH:MM:SS` |

- **`label="..."`** (optional): variable label (used by rules that check `variable_label`)
- **`length=N`** (optional): declared length (some rules check it)
- **`format=<fmt>`** (optional): SAS format spec (`DATE9.`, `TIME5.`, `BEST12.`, etc.) used by rules that check `variable_format`. Auto-derived for `Date`/`Time`/`DateTime` types unless overridden.
- **`codelist=<name>`** (optional): controlled terminology reference
- **Other keys**: silently ignored (forward compat)

### Data rows

Each data row is one line of pipe-delimited values, in the order columns
were declared:

```
VALUE | VALUE | VALUE
```

Fields are trimmed of leading/trailing whitespace. Use quotes only if needed
to preserve spaces (rare for test data).

**Missing values** (the loader never stores `null`; full grammar: the
`.cdt` provider's README, *Missing values*):
- A blank field → `""` in a `Char` column, `MissingValue.MIS` in a
  `Num` / `Date` / `Time` / `DateTime` column
- An **unquoted** `.`, `._` or `.A` … `.Z` → that SAS missing value, in
  **every** column type, `Char` included — the only way to write a missing
  character value (since 2026-09-17). Nothing else is a sentinel: `NA` is a
  value
- A quoted sentinel (`"."`) is the literal string
- A single `.` on a line by itself → the all-missing row, one `.` per column
  (useful for single-column tables or "data-insensitive" metadata-check rules)

**Date/time formats in data:**

| Declared type | Data value format | Example |
|--------------|-------------------|---------|
| `Date` | ISO 8601 date | `2020-01-15` |
| `Time` | ISO 8601 time | `14:30:00` |
| `DateTime` | ISO 8601 datetime | `2020-01-15T14:30:00` |

These are parsed by the loader and stored as SAS numeric values at read time.

## File naming convention

One `.cdt` file per test variant. Files are organized per-rule:

```
src/test/resources/net/cumba/corej/core/ruletestsuites/
├── cdisc/                  # CDISC family (CDISC-AD*, CDISC-CG*, CDISC-SEND-*)
│   ├── CDISC-AD0117/
│   │   ├── CDISC-AD0117-valid-ADLBC.cdt
│   │   └── CDISC-AD0117-invalid-ADLBC.cdt
│   └── ...
├── core/                   # CORE family (CORE-*)
│   └── ...
├── draft/                  # DRAFT family (DRAFT-*, unpublished; see draft/README.md)
│   └── ...
├── fda/                    # FDA family (FDA-SD*, SE*, CT*)
│   └── ...
└── pmda/                   # PMDA family (PMDA-AD*, SD*, CT*)
    └── ...
```

The subtree name is simultaneously the **assembled-package prefix**: a
`<family>/` scenario resolves its rule out of
`lib/corej-rules/rules/rules-<family>-*.json` and nothing else. That is
what routes the CDISC-SEND rules — they are `CDISC-*` ids assembled into
`rules-cdisc-sendig-*.json`, so they live under `cdisc/` and declare
`#library standard=sendig version=…` (or `sendig-dart` / `sendig-genetox` /
`sendig-ar`); there is no separate `send/` family. It is equally what keeps
the unpublished `DRAFT-*` rules out of every production package.

Three families require an explicit `#library standard=… version=…` /
`#library-ref` declaration on every scenario — `fda`, `pmda` and `draft`
(`requireDeclaredStandard()`); `cdisc` and `core` make it optional only to
keep their migrated scenarios working. Where a declaration *is* present the
membership assertion runs in every family.

Naming pattern: `{RULE_ID}-{valid|invalid}-{DOMAIN}.cdt`

For tests with multiple valid/invalid variants beyond the basic pair, use a
descriptive suffix: `CDISC-AD0278-invalid_multiple-ADAE.cdt`.

## Using `.cdt` files in Java tests

The base class `AbstractAdamRuleTest` provides assertion helpers that load
`.cdt` files and run the rule:

```java
// Simple case — the rule operates on the loaded table alone
@Test
void CDISC_AD0117_valid() {
    assertNoViolationCdt("CDISC-AD0117", "CDISC-AD0117/CDISC-AD0117-valid-ADLBC.cdt");
}

@Test
void CDISC_AD0117_invalid() {
    assertViolationCdt("CDISC-AD0117", "CDISC-AD0117/CDISC-AD0117-invalid-ADLBC.cdt");
}
```

For rules whose bindings look up the current dataset by name (e.g.,
baseline-lookup rules like CDISC-AD0181), use the self-resolver variant so
the loaded table is registered under its own domain name:

```java
@Test
void CDISC_AD0181_invalid() {
    assertViolationCdtSelfResolver("CDISC-AD0181", "CDISC-AD0181/CDISC-AD0181-invalid-ADLBC.cdt");
}
```

For cross-dataset tests that need multiple test tables:

```java
@Test
void CDISC_AD0204_invalid() {
    assertViolationCdtMulti("CDISC-AD0204",
            "CDISC-AD0204/CDISC-AD0204-invalid-ADSL.cdt",
            "CDISC-AD0204/CDISC-AD0204-invalid-DM.cdt");
}
```

All loaded tables are registered in the resolver under their dataset names,
and the rule is executed against the primary (first) table.

## RuleTest scenario format (`#!RuleTest`)

A `.cdt` file may also be a **self-contained rule-test scenario**: the rule
under test, the expected outcome, and the input data all live in one file.
These are discovered and run automatically by the per-family `@TestFactory`
classes (`RuleTestSuitesCdiscFactoryTest`,
`…DraftFactoryTest`, `…FdaFactoryTest`, `…PmdaFactoryTest`) — no Java glue per
test. A scenario file starts with the `#!RuleTest` shebang followed
by a short directive prelude, then one or more ordinary `dataset` blocks.

```
#!RuleTest
#test CDISC-CG0219 expect=noViolation domain=LB
#note "at least one timing variable present -> no violation"
#library standard=sdtmig version=3-4
#library model-variables LB --DTC:Timing --DY:Timing
dataset LB
col USUBJID type=Char
col LBDTC   type=Char
col DOMAIN  type=Char
---
 |  | LB
```

### Prelude directives

| Directive | Required | Meaning |
|-----------|----------|---------|
| `#!RuleTest` | yes (first non-blank line) | marks the file as a scenario |
| `#test <coreId> expect=violation\|noViolation\|skipped\|executionError domain=<NAME>` | yes | rule to run (by `Core.Id`), expected verdict, and the *primary* dataset (matched case-insensitively to a `dataset` name in the file) |
| `#note "<text>"` | no | human-readable description |
| `#expect-execution-error "<substring>"` | no | assert the engine's error message contains `<substring>`; requires `expect=executionError` (see *The `executionError` verdict*) |
| `#expect-skip-reason "<substring>"` | no | assert the engine's reason for not running the rule (or the scope gate's mismatch) contains `<substring>`; requires `expect=skipped`; not with `#expect-abort` |
| `#expectViolationCount <N>` | no | assert the rule fires exactly `N` times (see *Asserting where a rule fires*) |
| `#expectViolationAt [row=<N>] [severity=<LEVEL>] [nameOnly=<COL> ...] [COL=value ...]` | no | assert one fired location, optionally the check level it fired at, and the columns it lists by name without a value; repeatable, exact-set match |
| `#library <kind> ...` | no | inline CDISC-Library metadata (see below) |
| `#library-include <file.yaml>` | no | pull Library metadata from a YAML sidecar |
| `#library-ref standard=<id> version=<id> [ct=<pkg> ...] [product=<adam-product> ...] [substandard=<id>] [companion=none]` | no | run against **real** CDISC Library metadata, as held in our unified metadata store (see below); `product=` adds an ADaM metadata product after the IG; mutually exclusive with `#library` / `#library-include` |
| `#define <kind> ...` | no | inline synthetic Define-XML metadata — same grammar and merge order as `#library` (see *Real Define-XML sidecar* below) |
| `#define-include <file.yaml>` | no | pull synthetic Define-XML metadata from a YAML sidecar |
| `#define-xml <file.xml>` | no | run against a **real** Define-XML sidecar (same directory); serves `define_*` AND `define_vlm_*` accessors; mutually exclusive with `#define` / `#define-include` |
| `#ct-packages <pkg> [<pkg> ...]` | no | the run's **CT Packages** field, for a run-level CT-selection scenario; absent means a blank field. Ignored by the per-rule runner |
| `#ct-available none\|<pkg> [<pkg> ...]` | no / **yes** with a `TS` dataset | the CT packages the run's metadata store holds (run-level scenarios); absent means every package the `#ct-packages` field and the define reference is seeded. A scenario carrying a Trial Summary (`TS`) dataset **must** declare it, or the runner fails the scenario: the default is never widened by the TS's own packages |
| `#expect-abort "<substring>"` | no | the run must **abort** before any rule executes, with a message containing `<substring>`; requires `expect=skipped` |
| `#expect-ct-mismatch "<substring>"` | no | the completed run carries a `CT_Declaration_Mismatch` note containing `<substring>`; rejected together with `#expect-abort` |
| `#use-case <CODE>` | no | the run's **use case** (`PLAN-engine-tig-standard-runs` TX-D9), one code (`INDH`, `NONCLIN`, `PROD`, …) — the `.cdt` face of the CLI's `-uc` / `--use-case`. A rule whose `Scope.Use_Case` names only other codes is out of scope, judged **first** as production judges it, so `expect=skipped` with `#expect-skip-reason "use case INDH not in Scope.Use_Case [NONCLIN]"` pins it; the `#reported-absent` coverage is restricted to the use case too. Absent means a run naming no use case: every rule applies. One directive per scenario |
| `#run-product <product>` | no | the metadata product a run-level CT-selection scenario runs on, canonical and lower-case without the `standards/` prefix (e.g. `sendig/3-1-1`, `adam/adamig-1-3`, `tig/1-0/sdtm`); absent means `sdtmig/3-4`. It sets the run's rule package and store product, and with them the CT roots consumed and the Trial Summary family read. Ignored by the per-rule runner |
| `#collected-dates [month-names=<12 names>] [layout=<layout>] [day=<tokens>] [month=<tokens>] [year=<tokens>]` | no | the study's **collected-date convention** the scenario's run declares (PLAN-corej-engine-pack-l-gaps P10b, G-511): `month-names=` one table of twelve names, January first (repeat the key for each language); `layout=` one collected layout of `DD`, `MM` or `MON`, and `YYYY` between two of `-` `/` `.` (repeatable); `day=` / `month=` / `year=` that part's unknown-part tokens, comma separated, replacing the default set (empty declares none). The `.cdt` face of the CLI's `--date-month-names` / `--date-layout` / `--date-unknown-token` and the REST request's `collectedDates`. Absent means an **undeclared** run (the house convention): a rule reading `collected_date_convention` is SKIPPED. One directive per scenario; a declaration the engine refuses is a load error, in the engine's words. Ignored by the run-level CT-selection runner |
| `#dictionaries dummy` | no | run with the checked-in dummy external-dictionary bundle (see below) |
| `#codetable <ID> edition=<yyyy-MM-dd> domain=<D> key=<VAR>[,<VAR>…] value=<v>[,<v>…] codelist=<C-code> terms=<t>[,<t>…]\|* [role=result\|unit\|unclassified]` | no | one CDISC codetable pairing served to `codetable_terms`; repeatable; requires `#library-ref`; the lines replace the store's codetables part for the scenario (see *Codetables* below) |
| `#runLevel <LEVEL>` | no | the **run severity threshold** for this scenario — the weakest check level it evaluates (see *Check levels and the run threshold*) |
| `#reported-absent <DS> [<DS> ...]` | no | datasets that are **absent and whose absence the run reports** (2026-10-17): they become the engine's `reportedDatasets` for the rule-level run, so a rule reading a listed dataset is silenced (SKIPPED, or its reading branch dropped) while a rule that does not read it still runs. ⚠ Every listed name must be one the family package's **bare presence rules** report: production derives the set from the run's rules (`AbsentDatasetSkip.reportedDatasets` — an unscoped rule whose whole Check is `not ds_exists("<DS>")`, e.g. `FDA-SD1115` for TS), and the factory fails a scenario listing any other name. Names are upper-cased; an empty list, a name given twice, a second directive, or a dataset the scenario itself supplies — exactly, or as a split domain / supplemental family (`LBCH` + `LBHE` supply `LB`, `SUPPAE1` + `SUPPAE2` supply `SUPPAE`) — is a load error. Ignored by the run-level CT-selection runner |
| `#absent <DS> [<DS> ...]` | no | datasets the rule's scope names (`Scope.Domains.Include`) and **the study lacks** (`PLAN-feature-engine-absent-dataset-record` D-AR-8): the scenario is judged on the engine's **absence record** (`ScopeAbsence`, the *Skipped Rules* entry a run writes per explicit `Include` name the study does not hold: `dataset <DS> is not in the study; Scope.Domains.Include <list> names it`), never on the `domain=` dataset's scope text. PASS iff every listed name has an entry whose reason contains the `#expect-skip-reason` text (substring; with several names the one text must occur in **each** entry). Requires `expect=skipped` and `#expect-skip-reason`; the `domain=` dataset must be **outside** the rule's scope (the rule is never run on it; a `domain=` the rule runs on fails the scenario). No entry for `ALL`, a `--` wildcard, a class, an `Exclude`-matched name, a split (`QS1` + `QS2` hold `QS`) or reference dataset, or a use-case-excluded rule. Names are upper-cased; an empty list, a name given twice, a second directive, or a name the scenario holds as a `dataset` block is a load error. Example: `corej/COREJ-SDTM-5000/COREJ-SDTM-5000-skipped_no_ex_dataset-DM.cdt` |

The verdict asserts both the rule's **execution state** and its violations:

| `expect=` | the rule must… | and… |
|---|---|---|
| `violation` | have **executed** | fired at least once |
| `noViolation` | have **executed** | not fired |
| `skipped` | **not** have executed | — |
| `executionError` | have **failed** — the engine reported `RuleExecutionStatus.ERROR` | — |

`skipped` is the deliberate *unmet-requirement* contract: a rule that cannot answer on this
dataset must skip, and the scenario exists to prove it. Before this verdict existed such
scenarios had to borrow `noViolation` — which asserted nothing, because a skipped rule reports
zero violations and is indistinguishable from one that ran and found nothing. That is how a
fixture rots: tighten a rule's requirements, or trim away the column one of them needs, and the
scenario keeps passing while exercising nothing. `violation` / `noViolation` now fail with the
engine's own skip reason when the rule does not run, and with its **error message** when the rule
errored.

#### The `executionError` verdict

A rule that **errors** is the same hole one step further along: it reports no real violations
either, so before this verdict existed an error scenario had to borrow `noViolation` — and passed
while exercising nothing, exactly as a skip scenario did. `executionError` is the positive form:
*this rule is supposed to fail on this fixture, and here is why.*

```
#!RuleTest
#test CDISC-CG0040 expect=executionError domain=AE
#expect-execution-error "use num(AGE)"
#note "AGE is Char in this submission, so `AGE > 5` is a rule defect (R3) and must ERROR"
dataset AE
col STUDYID type=Char
col AGE    type=Char
---
CDISC01 | 25
---
```

- **The rule must have been reached.** A rule that merely *skipped* does not satisfy the verdict —
  the failure names the skip reason and tells you to write `expect=skipped` instead.
- **`#expect-execution-error` is optional but strongly recommended.** Without it the scenario
  asserts only *that* the rule failed, so an unrelated breakage — a typo in the fixture, a
  `Match_Datasets` resolution failure, an NPE — keeps it green while the failure it was written to
  pin has silently gone away. The payload is matched case-sensitively with `String.contains`,
  because an error message is a sentence the engine may reword at the edges: pinning it whole makes
  every wording improvement a corpus-wide edit, pinning nothing tells two different failures apart
  not at all. A substring is the smallest thing that distinguishes them.
- The directive is **rejected on any other verdict** — dead text that reads like an assertion is
  worse than no assertion.
- **Ruling R7** (owner, 2026-09-13): *a rule that can error needs a `.cdt` scenario proving it
  errors.* See [`plans/done/PLAN-column-type-conformance.md`](../../../../../../../../../plans/done/PLAN-column-type-conformance.md).

##### ⛔⛔ `executionError` is NOT `severity=ERROR` — the names collide, the meanings are opposite

`ERROR` already occurs twice in this format and means a **check severity level** both times:

| spelling | what it is |
|---|---|
| `#expectViolationAt severity=ERROR` | the level a violation **fired at** — the rule *ran and found something* |
| `#runLevel ERROR` | the run's severity threshold — which levels are evaluated at all |
| `expect=executionError` | the rule **could not run**: it was reached and it failed |

The verdict is deliberately spelled with the longer `executionError` rather than `error` for this
reason. `#expectViolationAt severity=ERROR` and `#test … expect=…` can sit two lines apart, and a
verdict spelled `expect=error` beside them is the classic silent-disarming shape: the author writes
the word they mean, lands on the wrong concept, and gets a green test asserting something else.
`expect=error` is therefore **not accepted at all** — the parser rejects it and names
`executionError` in the failure, rather than guessing which one was meant.

The requirements a `skipped` scenario can be built on
(spec [Field: `Requirements`](../../../../../../../../../corej-rules/documentation/CORE-RULES-SPECIFICATION.md#field-requirements)):

| requirement | the scenario withholds | the rule skips because |
|---|---|---|
| `Requirements.Variables.All` | one listed column | **every** entry must be present |
| `Requirements.Variables.Any` | **all** listed columns — withholding one is not enough | the leg is unmet only when *every* entry is absent |
| `Requirements.Variables.None` | nothing — it **adds** a listed column | no listed entry may be present |
| `Requirements.Variables.All_Or_None` | **one** entry of a group, keeping the others | a group is unmet only when partly present — withholding the whole group is the all-absent case, which runs |
| `Requirements.Datasets` | the whole `dataset` block for that name | the run must carry it |
| a qualified `DATASET.VARIABLE` entry | the foreign `dataset` block, or that column in it | the foreign metadata decides the entry |

When a scenario lacks several of the columns these requirements name, the rule skips on the FIRST unmet facet
only, in the gate's order — `All` entry by entry, then `Any`, then `None`, then `All_Or_None` — and its skip reason
names that one; every other missing column is beside the cause, not the cause.

⚑⚑ **Field-name note, 2026-08-24.** A variable requirement used to be spelled
`Scope.Variables.Include` / `.Exclude`; it is now
`Requirements.Variables.All` / `.None`, with the new `.Any` facet
(`plans/done/PLAN-scope-requirements-split.md`, owner requirement #6). ✅ **The corpus has moved, and the
`#note` lines moved with it.** Measured 2026-08-24: `rules-src` and all 56 shipped packages carry
**zero** `Scope.Variables` blocks, the model no longer binds the field, and a corpus rule carrying
it fails to load (gate R1). The **425 `#note` lines, in 425 scenario files**, that said
*"`Scope.Variables.Include` gates the rule to SKIPPED"* were re-spelled to
`Requirements.Variables.All` in the same wave — one mechanical sweep, so the suite never described
a field that does not exist. ⚠ A `#note` is prose — nothing parses it — so no scenario's verdict
turns on which spelling it uses, and no verdict changed either when the corpus moved or when the
notes were swept.

⚠ **`Any` needs the whole set withheld.** A two-entry `Any` whose *first* entry is missing is
still satisfied by the second, so a scenario that removes only one column proves nothing about
the disjunction — it cannot tell a correct implementation from one that answers on entry 1.

A file may contain several `dataset` blocks (for cross-dataset rules); each is
registered in the resolver under its own name and the `domain=` one is the primary
table.

### Asserting where a rule fires

By default a scenario only checks *whether* the rule fires. The optional
`#expectViolationCount` / `#expectViolationAt` directives additionally pin
*where* it fires. They are purely additive — a scenario without them behaves
exactly as before. When `#expectViolationAt` lines are present the match is an
**exact set**: the fired locations must equal the declared ones (no missing, no
extra). Numeric values compare numerically, so `AESEQ=1` matches a `Num` cell
stored as `1.0`.

```
#!RuleTest
#test CDISC-CG0387 expect=violation domain=AE
#expectViolationCount 1
#expectViolationAt row=4 AESER=Maybe
dataset AE
col USUBJID type=Char
col AESEQ   type=Num
col AESER   type=Char
---
001 | 1 | Y
001 | 2 | N
002 | 1 |
003 | 1 | Maybe
```

Rows 1–2 are fine, row 3 is empty and is not flagged, row 4 fires.
⚠ **Never write those notes as `# …` on a data row.** `CdtLoader` recognises a
comment only when `#` is the *first* character of the line, so a trailing
`# row 4 — fires` becomes part of the last cell (`AESER` = `Maybe    # row 4 —
fires`) and the pin silently stops matching. Put the commentary outside the
block, or on its own `#`-leading line.

- **`#expectViolationCount <N>`** — the rule must fire exactly `N` times. Use it
  alone when you only care about the count, or alongside `#expectViolationAt`
  (then `N` must equal the number of `#expectViolationAt` lines).
- **`#expectViolationAt [row=<N>] [severity=<LEVEL>] [nameOnly=<COL> ...] [COL=value ...]`** —
  one fired location, repeatable. `row=N` is the **1-based** data-row number (the *N*th line
  under `---`); `severity=<LEVEL>` pins the check level the violation fired at (see
  *Check levels and the run threshold*); `nameOnly=<COL>` (repeatable, one column per token) pins
  that the violation **lists `COL` by name without a value** (see *Name-only columns* below).
  All three keys are **reserved** and are never column constraints. Each `COL=value` is matched
  against the violation's projected output variables first, then the primary table's column
  `COL` at the fired row — **unless the violation lists `COL` by name, in which case a value pin
  fails and the table is never read.**
  ⚠ That fallback means a pin **cannot see an exclusion**: when a rule's
  `Output_Variables` carries `"!COL"` (R-9.12, `Fix #354`) the projection has no
  `COL` key, so the checker quietly reads the primary table's `COL` cell
  instead — a physical-column pin still passes, and a pin on an excluded
  *engine virtual* (`variable_name`, `$id`, `DS.COL`, …) fails because there is
  no table column to fall back to; and on a **per-domain** rule it compares the
  wrong cell outright, because the row it indexes by is a column index (see the
  rule-class list below), not a data row. A green scenario is therefore not
  evidence that an exclusion took effect; assert it in a Java test on
  `violation.getValues().containsKey(...)` (pinned by
  `ExcludedOutputVariablePinFallbackTest` in `corej-ruletest`).

**Pick the addressing by rule class:**

- **Record-level (value-based) rules** — address by `row=` (optionally with
  identity pins like `USUBJID=…` / `--SEQ=…` under the column the run reads its
  sequence from: `AESEQ=` on `AE`, `QSSEQ=` on a split `QSCG`, `MHSEQ=` on `APMH`,
  `ASEQ=` on ADaM). The engine reports a real data row for these, and its raw
  columns carry their values.
- **Variable-metadata / dataset-level (per-domain) rules** — the engine's row is
  a column index or `0`, so **do not** use `row=`. Pin by the projected output
  variable instead, e.g. `#expectViolationAt variable_name=AEFOO`; a raw column such a
  finding projects is **name-only** — pin it `nameOnly=COL`, never `COL=value`.
- **Wildcard / template rules** (e.g. `*FL`, `ANLzzFN`) — a row can fire under
  several concrete expansions, producing multiple violations on the same row;
  an exact-set scenario must enumerate each. Prefer adopting location
  assertions on non-wildcard rules first.

Validation: `#expectViolationAt` and `#expectViolationCount ≥ 1` require
`expect=violation`; `#expectViolationCount 0` requires `expect=noViolation`.

#### Name-only columns

**A raw column's value is printed only on a record-level finding** (owner, 2026-10-04;
`<meta>/plans/done/PLAN-finding-values-record-level-only.md` V1–V8). A dataset verdict (a
presence-class rule such as `var_exists("AETERM") and not var_exists("AEDECOD")`, a
`record_count()` comparison, a Study rule), a Dataset-sensitivity rule evaluated row by row
(one finding at its first firing row) and a column-level per-variable finding all **list** their
raw columns — bare, `--`-resolved, SUPP-delivered or `DS.COL` — **by name without a value**
(`Violation.getNamedColumns()`): the finding is about the dataset or the variable, so row 0's
cell was never a fact about it. The finding's own values still print — a dataset-scope
`$binding`, `record_count`, `dataset_name`, the `variable_*` / `library_variable_*` / `define_*`
metadata. A **per-row** binding (e.g. `$end: AEENDTC`) is listed by name like a raw column —
pin it `nameOnly=$end` (owner Q-C, 2026-10-05). A Group finding is unchanged: its raw columns
report the group's distinct set (D94c).

```
#!RuleTest
#test CDISC-AD0366 expect=violation domain=ADSL
#expectViolationCount 1
#expectViolationAt nameOnly=RANDFL "$RANDFL_Y_COUNT"=1
```

- `nameOnly=COL` asserts the column is listed; a `COL=value` pin (the empty `COL=` included) on a
  listed column **fails** — the checker never falls back to the table cell for it, because that
  fallback is exactly what would have kept a `RANDFL=Y` pin green against row 1's cell after the
  engine stopped printing it. The failure message names the columns and the spelling to use.
- An **absent** column is in neither channel (it is omitted, as before), so neither `nameOnly=`
  nor `COL=value` can pin it.
- On a violation that lists anything by name, **no** `COL=value` pin is read from the table cell
  at its row — that row is no record of a non-record finding, so such a pin passed on the
  fixture's row, not on the finding (CDISC-AD0661's `DOSEDURU=HOURS`, re-spelled as `#note`).
  Only the row anchors `USUBJID` / `--SEQ` may still locate the firing row; say anything else in
  the scenario's `#note`.
- `-Dbackfill.locations=true` emits `nameOnly=` pins from the engine's list, so a back-fill
  cannot erase them (the same self-deleting shape the `$` and `severity=` pins guard against).

Most existing scenarios were back-filled with these directives by running the
factories with `-Dbackfill.locations=true` (which captures the locations the
engine currently produces; `-Dbackfill.dryRun=true` reports without writing).

### Check levels and the run threshold

A rule may state a different check **per severity level** — a `Check:` whose keys are `REJECT` /
`ERROR` / `WARNING` / `INFO` rather than a single condition (spec:
[Level-keyed `Check`](../../../../../../../../../corej-rules/documentation/CORE-RULES-SPECIFICATION.md#level-keyed-check)).
A rule with a plain `Check:` declares exactly one level, at its `Severity`, which is every rule in
the corpus today. Two directives address that:

- **`#runLevel <LEVEL>`** — the scenario's **run threshold**: the weakest level it evaluates.
  `Reject` / `Error` / `Warning` / `Info`, case-insensitively; at most one per file. It is the
  `.cdt` face of the CLI's `--severity-level` and the REST `CheckRunRequest.severityThreshold` —
  all three set the same value.
- **`#expectViolationAt … severity=<LEVEL>`** — pins the level a violation fired *at*. `severity`
  is a **reserved key**, like `row`: it is not a column constraint, and `severity=ERROR` never
  means "the column named `severity` holds ERROR". A pin counts as a pin, so
  `#expectViolationAt severity=ERROR` on its own is a complete directive.

⚠⚠ **A scenario that declares no `#runLevel` runs at the engine default, `Warning`** — so
`REJECT` + `ERROR` + `WARNING` evaluate and **`INFO` does not**. Every scenario in this suite is
therefore a default-threshold scenario, and a scenario that pins an `INFO` violation without
`#runLevel Info` pins a level that never ran. Levels below the threshold are not evaluated at all,
and a rule whose only level is below it is **skipped with a stated reason** — `expect=skipped`,
not `expect=noViolation`.

```
#!RuleTest
#test CDISC-CG0999 expect=violation domain=DM
#runLevel Info
#expectViolationCount 2
#expectViolationAt row=1 severity=ERROR
#expectViolationAt row=2 severity=INFO
```

⚑ Levels are evaluated strictest first and **first claim wins**: a row claimed by a stricter level
is never re-reported by a weaker one, so the two pins above are two *different* rows. Expecting the
same row at two levels is a scenario that can never pass.

⛔ **The threshold is a run option and nothing else.** No rule and no rule package may carry one —
the loader rejects every spelling of it. `#runLevel` configures *this scenario's run*, never the
rule.

### Real Define-XML sidecar (`#define-xml`)

The synthetic `#define` / `#define-include` channel serves the `define_*`
operand level from hand-authored key/value metadata — but it cannot serve the
**value-level** (`define_vlm_*`) accessors, which need a real where-clause
model. For those (rule type `Value Check against Define XML VLM`), and for any
define scenario that prefers production-faithful wiring, point at a small real
Define-XML file in the same directory:

```
#define-xml FDA-SD1229-define.xml
```

The runner parses the sidecar (`DefineXmlParser`) and wires **both** the
define-metadata provider (`DefineXmlMetadataProvider`) and the per-record VLM
resolver (`VlmResolver.from`) from the same parsed model — exactly the
production Define-XML path. Mutually exclusive with `#define` /
`#define-include` (both would compete for the define-provider slot); combines
freely with any library channel. The sidecar is not a scenario (no shebang),
so the factories never pick it up directly. See
`fda/FDA-SD1229/FDA-SD1229-define.xml` for a minimal ValueListDef fixture.

The sidecar's `ItemGroupDef Domain=` declarations reach the scope gate as well as
the run (`PLAN-bugfix-split-member-row-identity` SRI-D5 / D6): a `DOMAIN`-less
member the sidecar declares (`FACE` with `Domain="FA"`) is scoped, classed and
run under the declared domain, as a study run's Define places it. The sidecar
is read **before** the scope gate, so one that cannot be read fails the scenario
(`SIDECAR`) whatever its `expect=`, an out-of-scope `expect=skipped` included.

Note for the synthetic channel: `define_variable_name` (the usual "variable is
declared in the define" guard) reads the `name` key, so declare it explicitly:
`#define variable-metadata DM AGE name=AGE label="Age"`.

### Sidecars are confined (`SidecarResolver`)

`#library-include`, `#define-include` and `#define-xml` name a sidecar
**relative to the scenario's directory**, and the runner resolves it through
`SidecarResolver` (the rule-test harness), confined to a tree the host
chooses — the corpus passes its suites tree, the rule editor its checkout. A
payload is refused (a red scenario, `SIDECAR` / `PARSE`) when it:

- is empty, absolute or not a valid path;
- climbs out of the tree with `..` (climbing *inside* it is fine);
- passes through a symbolic link, a junction or another redirection on **any**
  component — even one that points back into the tree;
- differs in case from the file on disk, or is not a regular file.

A tree reached through a link of its own (a checkout under a linked
directory) still resolves its sidecars: both the tree and the scenario's
directory are compared as real paths. Messages name the payload and paths
relative to the tree, never an absolute path or file content. Every corpus
sidecar is a plain file name beside its scenario, so confinement changes
nothing for the corpus. `RuleTestCdt.load(Path)` without a resolver confines
`#library-include` / `#define-include` to the scenario's own directory.

### External dictionaries (`#dictionaries`)

Rules using the `valid_external_dictionary_*` operators need an external
dictionary (MedDRA, WHODrug, UNII, SNOMED, MedRT, Neoplasm, LOINC, ...). A
scenario opts in with:

```
#dictionaries dummy
```

`dummy` — the only supported value — loads the dummy bundle the host hands
the runner (`RunEnvironment.dictionariesDir`; the corpus passes its checked-in
`src/test/resources/dictionaries/*.json`, all types above) via
`RuntimeDictionaryProvider.loadDirectory` and hands it to the engine.
Scenario data must use terms/codes from those dummy files. Without the
directive no provider is supplied, so a dictionary-dependent rule **SKIPs**
via its `dictionary_available` gate — which makes an undirectived
`expect=noViolation` scenario pass vacuously. Always pair a `noViolation`
dictionary scenario with an `expect=violation` twin so a missing bundle is
caught (the twin would stop firing).

### Codetables (`#codetable`)

Rules using `codetable_terms(codetable=, key=, role=)` read the CDISC codetables a user seeds into the
metadata store. The corpus fixture store seeds none, so a scenario declares the pairings it needs, one
line per pairing (`ScenarioCodetables`, lane ENG2-CORE G-350). The key values below (`XXTEST2`, …) are
invented: a codetable's own pairings are CDISC members-only content and never appear in an example.

```
#library-ref standard=sdtmig version=3-4 ct=sdtmct-2026-03-27
#codetable DD edition=2023-06-30 domain=DD key=DDTESTCD value=XXTEST2 codelist=C66742 terms=N,U,Y
#codetable DD edition=2023-06-30 domain=DD key=DDTESTCD value=XXTEST3 codelist=C127262 terms=*
#codetable ONCOLOGY edition=2026-03-27 domain=RS key=RSCAT,RSTESTCD value="XXCAT 1.1",XXTEST4 codelist=C96785 terms=*
#codetable SC edition=2026-03-27 domain=SC key=SCTESTCD value=XXTEST5 codelist=C66781 terms=DAYS,WEEKS role=unit
```

- One line pairs the key tuple `value=` (one value per `key=` variable, same order) with the listed
  `terms=` of codelist `codelist=`, or with the **whole** codelist (`terms=*`, expanded through the bound CT).
- The keys are fixed: `edition domain key value codelist terms role`, all but `role` required; a duplicate or
  unknown key is refused. `edition` is `yyyy-MM-dd`, `codelist` a C-code, each `key` a variable name, and the
  `key` / `value` counts agree. `<ID>`, `domain=` and `key=` are upper-cased; values and terms keep their case.
- Lists split on `,`; a list holding a space is quoted, as a whole (`terms="MARRIED,NEVER MARRIED"`) or per
  item (`value="XXCAT 1.1",XXTEST4`). An item holding a comma is quoted on its own, inside the quoted list:
  `terms="\"Q AXIS, LEFT AXIS DEVIATION\",NORMAL"` reads the two terms `Q AXIS, LEFT AXIS DEVIATION` and
  `NORMAL` (`\"` and `\\` escape inside such an item). An unquoted item with a space beside a comma is
  refused (that is a comma term missing its own quotes), as are an empty item and an unterminated item quote.
- `<ID>` must be one of the known codetable ids (`CV DD EG GF GI IG MK ONCOLOGY RE RP SC SR SS TS UR VS`).
- `role=` is `result` by default; `unit` pairings answer only `role="unit"`; `unclassified` pairings are never
  answered and empty their tuple under every role.
- Lines with the same (`ID`, `edition`) form one edition, lines with the same (`domain`, `key` set) one sheet.
  They **replace** the store's codetables part for that scenario; a `#library-ref` scenario with no
  `#codetable` line reads the store's own part (the fixture has none ⇒ the rule is SKIPPED, not seeded).
- `#codetable` without `#library-ref` is refused: a hermetic `#library` serves no codetables.

What the rule is judged against:

- **The edition in force** is the newest edition dated **on or before the bound CT** (the `ct=` of
  `#library-ref`). An edition dated after it is not in force ⇒ SKIPPED. A judged scenario therefore declares an
  edition no later than its `ct=` date; pin the later edition with an `expect=skipped` case. The fixture's newest
  SDTM CT is `sdtmct-2026-03-27`, so the 2026-09-25 ONCOLOGY / SC / RP codetables are declared at 2026-03-27 in
  the corpus scenarios (their terms are the 2026-09-25 files').
- **Only a non-extensible codelist is judged:** a tuple answers its terms only when every RESULT codelist paired
  with it is non-extensible in the bound CT; an extensible pairing (or an `unclassified` line on the tuple)
  answers `[]`. A firing scenario needs a non-extensible pairing (NY, C66742). A codelist the bound CT lacks
  ⇒ SKIPPED.
- ⚠ **A codetable SKIP under `expect=violation` / `noViolation` fails the scenario** (`VERDICT`: "… declares
  expect=violation but the rule never executed: SKIPPED: Rule skipped — codetable_terms: <reason>"). In a
  `#library-ref` scenario the codetable part and the CT are the scenario's own input (`#codetable` lines,
  `ct=`), so a forgotten line, an edition after the bound CT or a codelist the CT lacks is a fixture error,
  not an unavailable store (review REV-A H1; it used to abort as `REF_NOT_EXECUTED`). A provider that
  serves no codetables at all fails it too, as every store that cannot answer the rule does since EG-D3 (below:
  *Skip behaviour*). An `expect=skipped` case pins its arm with
  `#expect-skip-reason "<substring>"`, e.g. `#expect-skip-reason "is dated on or before the bound CT"` for
  an edition after `ct=`, `"no codetables are seeded"` for no line at all.

### Supplying CDISC-Library metadata

Rules that read CDISC-Library metadata (required/expected variables, column
order, codelists, variable metadata, dataset class, …) get it from an
in-memory provider built from `#library` directives — **no live Library or
define.xml is contacted**. Values are synthetic: a label-comparison rule can
assert `"My Label"` against `"Other Label"`.

```
#library standard=<id> version=<id>          # e.g. standard=sdtmig version=3-4
#library required-variables    DOMAIN VAR VAR ...
#library expected-variables    DOMAIN VAR VAR ...
#library column-order          DOMAIN VAR VAR ...
#library model-column-order    DOMAIN VAR VAR ...
#library custom-domain         DOMAIN [DOMAIN ...]
#library codelist-terms        CODELIST TERM TERM ...
#library published-ct-packages PKG [PKG ...]
#library standard-domains      DOMAIN [DOMAIN ...]
#library dataset-class         DOMAIN CLASSNAME
#library domain-variables      DOMAIN NAME:ROLE NAME:ROLE ...
#library model-variables       DOMAIN NAME:ROLE NAME:ROLE ...
#library model-class-variables CLASS NAME:ROLE NAME:ROLE ...
#library model-qualifier-label  NAME "LABEL"
#library codelist-extensible    CODELIST true|false
#library codelist-term-mappings CODELIST SUBMITTED=Decoded SUBMITTED=Decoded ...
#library variable-metadata      DOMAIN VAR key=value key=value ...
#library dataset-metadata       DOMAIN key=value key=value ...
#library codelist-codes         DOMAIN VARIABLE TERM=Cxxxxxx TERM=Cxxxxxx ...
#library codelist-term-ccodes   CODELIST TERM=Cxxxxxx TERM=Cxxxxxx ...
#library codelist-term-synonyms CODELIST TERM SYN [SYN ...]
#library codelist-meta          CODELIST ccode=Cxxxxxx pref="NCI Preferred Term"
#library codelist-attributes    PKG "ATTRIBUTE" VALUE VALUE ...
```

The last four keyword-payload kinds (`codelist-extensible`,
`codelist-term-mappings`, `variable-metadata`, `dataset-metadata`) plus the
2026-09 codelist channels (`codelist-term-ccodes`, `codelist-meta`) are the
most recent additions.

- **`standard-domains`** declares the library's canonical dataset (domain)
  names — what `MetadataProvider.getStandardDatasetNames()` serves. A rule
  whose `Expansion:` directive sets `known_domain_only: true` reads exactly
  this list to decide whether a captured prefix is a real parent domain
  (`AESEQ` → `AE` yes, `ASEQ` → `A` no). **Declaring the kind at all is what
  makes the filter decidable**: with no `standard-domains` line the provider
  serves `null`, the filter cannot be applied, and the rule is *skipped with
  a reason* rather than expanded over ADaM's own `ASEQ` / `SRCSEQ` / `RECSEQ`.
  An explicitly empty declaration means "the library attests no domains",
  which is a different statement from "unknown".

- **`variable-metadata`** keys are passed through verbatim; the engine reads
  these canonical keys: `label`, `simpleDatatype` (note: *not* `datatype`),
  `core`, `role`, `ordinal`, `codelist`. Quote values with spaces:
  `label="Reported Term"`.
  ⚑ The codelist-derived keys a check reads through `var_codelist_*("LIBRARY")`
  (`codelist_coded_values`, `codelist_extensible`, and since G-514
  `codelist_term_synonyms` / `codelist_term_pref_terms`, each a JSON list such as
  `codelist_term_synonyms="[\"Female\",\"Male\"]"`) are also passed through
  verbatim: a hermetic row **declares** them, it does not derive them from the
  `codelist-term-synonyms` lines or from any codelist. A check that reads the
  term synonyms or preferred terms is therefore scenario-tested under
  `#library-ref` on the real store, never only against self-declared lists.
- **`dataset-metadata`** stores arbitrary `key=value` pairs for a domain;
  `dataset-class DOMAIN X` is sugar for `dataset-metadata DOMAIN className=X`.
- **`codelist-extensible`** defaults to `true` for any codelist not mentioned,
  so you only need it to assert the non-extensible (`false`) case.

- **`codelist-codes`** declares the codelist bound to *one variable* as a
  **submission value → NCI concept id** map — what
  `MetadataProvider.getCodelistCodeMap(domain, variable)` serves, and the only
  input of the `library_variable_code_pair_matches` accessor (`FDA-CT2003` /
  `PMDA-CT2003`). Paired `--TESTCD` / `--TEST` codelist terms share their concept
  id in the CDISC CT, which is exactly what the rule compares, so a code/decode
  scenario declares **both sides**:

  ```
  #library codelist-codes LB LBTESTCD ALB=C64431 BILI=C64433
  #library codelist-codes LB LBTEST   Albumin=C64431 Bilirubin=C64433
  ```

  Term keys are matched against the cell **verbatim** (case-sensitively, decodes
  included); the domain and variable keys fold to upper case like every other
  `#library` kind. Declaring the same (domain, variable) twice replaces the map.

  ⚠ **Both sides are required and the fire is symmetric.** With only the code
  side declared, the partner's map is empty, the accessor returns *no decision*
  and the rule is silent — a fixture that declares one side is vacuous. With both
  declared, a mismatching row fires **twice**: once with `variable_name=LBTESTCD`
  (partner found by stripping the `CD` suffix) and once with `variable_name=LBTEST`
  (partner found by the unique-concept-set fallback in
  `ExprCompiler.resolvePartner`). Pin both, or the exact-set location check fails.

  An undeclared variable has an empty `codelist-codes` map, so CT2003 never
  fires — that is also why an `expect=skipped` is *not* reachable for it: its
  skip gate is a **null Library provider**, and every `fda` / `pmda` scenario
  must declare `#library standard=…`.

- **`codelist-term-synonyms`** (2026-10-17) declares the CT **synonyms** of one
  term of one codelist — what `codelist_terms(returntype="synonym")` reads. One
  line per term; quote a synonym that contains spaces
  (`#library codelist-term-synonyms UNIT g Gram "gram unit"`). The term must also
  be on that codelist's `codelist-terms` line (checked after every line is read,
  so the order does not matter); an unknown codelist or an unlisted term is a load
  error naming the line, and a second line for the same term replaces its
  synonyms. A term with no line has **no** synonyms, so a synonym rule SKIPs —
  as it does on store data without synonyms. Synonyms are served **as stored**
  (`Gram`, not `GRAM`): a rule that folds the data side must fold the list too.
  The YAML sidecar has no synonyms key yet. `#library` only: under `#define` the
  kind is a load error naming the line (nothing reads synonyms from the define).

- **`codelist-term-ccodes`** declares one codelist's **term submission value →
  NCI concept id ("C-code")** map — the term-conceptId channel of
  `MetadataProvider.getCodelist`, which is what
  `codelist_terms(level="term", returntype="code")` resolves through
  (`CDISC-CG0001`). Same shape as `codelist-term-mappings`:
  codelist key folds to upper case, term keys are verbatim.

  ⚠⚠ **Not `codelist-codes`**, despite the near-identical name: that kind is
  *(domain, variable)*-scoped and feeds only `getCodelistCodeMap` / CT2003.
  The two are not interchangeable and must not be conflated.

  ⚠ **Route each representation down its own channel.** `codelist-terms`
  carries real submission values (`AE`, `LB`), `codelist-term-ccodes` carries
  the C-codes. Feeding C-codes through `codelist-terms` is the self-disarming
  fixture shape that kept CDISC-CG0001 green while production was
  wrong (PLAN-codelist-terms-returntype.md §2.3) — the suites now discriminate.

  A codelist declared on none of the codelist channels has **no**
  `getCodelist` view: every `codelist_terms` shape other than
  `(level="term", returntype="value")` then degrades to an unusable
  answer and the rule SKIPs (the engine's honest-degradation contract). A codelist declared with terms but no ccodes yields an **empty**
  `(term, code)` projection — also a SKIP — exactly like a real library that
  does not model the field.

- **`codelist-meta`** declares the codelist's **own** attributes: `ccode=` its
  NCI concept id, `pref=` its NCI preferred term. The codelist's own submission
  value is the directive key itself. These feed the
  `codelist_terms(level="codelist", ...)` shapes.

- **`codelist-attributes`** declares one **CT package**'s values of one
  attribute — what `MetadataProvider.getCodelistAttribute(pkg, attribute)`
  serves, and the only input of the `get_codelist_attributes` function
  (`CDISC-CG0288`, PLAN-binding-expressions). The package id is the one the
  function derives per row from the target and version values
  (`TSVCDREF = "CDISC CT"`, `TSVCDVER = 2024-09-27` → `sdtmct-2024-09-27`
  under an SDTM standard); quote an attribute with a space:

  ```
  #library codelist-attributes sdtmct-2024-09-27 "Term CCODE" C49488 C66731
  ```

  ⚠ An undeclared package or attribute answers an **empty** list, and the
  function refuses an empty answer: the rule is `skipped`, never silently
  passed. So — unlike `codelist-codes` — `expect=skipped` IS reachable here
  with a Library present, and `CDISC-CG0288` pins both SKIP arms: no `#library`
  line at all (no Library provider) and a `#library` that lacks the package the
  rows name.

- **`model-qualifier-label`** (2026-11-03, `PLAN-corej-engine-sdtm-increment-gaps`
  G-400) declares the SDTM model's label of one Events / Interventions qualifier
  `--NAME`, the input of `model_qualifier_label(FATESTCD)`
  (`#library model-qualifier-label SEV "Severity/Intensity"`): the first token
  is the qualifier's **name** without `--`, one line per name, the name exact
  (case-sensitive). ⚠ **None declared ⇒ the model is not served, and a rule
  calling `model_qualifier_label` or `model_qualifier_name` is SKIPPED**; once
  one line is declared, an undeclared name is not a qualifier (the function's
  computed missing). A line without both tokens, with a third, or with a blank
  label fails the scenario load. A scenario expresses a two-class disagreement
  (`DECOD`, `LOC`, `MODIFY`) by leaving the name undeclared.
  The same lines serve the reverse, `model_qualifier_name(FATEST)` (2026-11-06,
  `PLAN-engine-model-qualifier-fragment` G-414), **inverted**: a label declared
  for exactly one name answers that name; a label no line declares answers the
  computed missing; a label declared for **two** names answers the computed
  missing too — the reverse's ambiguity, a shape no model in the metadata store
  has, so such a scenario is a contract pin and says so.
  ⚠ **The harness holds one label per name** (a second line for the same name
  replaces the first), so it **cannot declare a two-class name**: a two-class
  case of either function (the reverse answers `DECOD` for each of its two
  labels) runs under `#library-ref` on the real store, never hermetically.
  ⚠ **The harness applies neither the FA usage filter nor the Topic filter**: a
  declared line is a qualifier by declaration, so a case about a Topic variable
  (`--TERM` / `--TRT`, which the engine's walk skips) or an AE-only root runs
  under `#library-ref` too.
- **`model-class-variables`** (EC-85) declares the SDTM model's variable table
  for *one general observation **class*** — what
  `MetadataProvider.getModelVariablesForClass(class)` serves, and the input of a
  `get_model_filtered_variables(…, model_class=…)` call. The map
  is **class-keyed** (`EVENTS`, `INTERVENTIONS`, `FINDINGS`, `FINDINGS ABOUT`,
  case-folded) where `model-variables` is **domain-keyed**; the two never read
  each other. Names are declared **unsubstituted** (`--TERM`) exactly like
  `model-variables`, and the function substitutes the *scenario dataset's*
  prefix — so an `EVENTS` table asked from `BW` answers `BWTERM`. A
  `FINDINGS ABOUT` table must be declared in full (the production resolver's
  FINDINGS splice is not replayed by the harness). Declaring a class twice
  replaces its list. A class the scenario does **not** declare is served empty,
  which the function turns into *library not available* — the rule is
  **skipped**, never evaluated against an empty set — so a class-selecting rule
  with no `model-class-variables` line pins `expect=skipped`:

  ```
  #library model-column-order      BW STUDYID DOMAIN USUBJID BWSEQ BWTESTCD BWORRES BWDTC
  #library model-class-variables   EVENTS        --TERM:Topic "--DECOD:Synonym Qualifier"
  #library model-class-variables   INTERVENTIONS --TRT:Topic "--DOSE:Record Qualifier"
  ```

A directive value that contains whitespace, `=`, or `"` must be quoted, e.g.
`#library variable-metadata LB LBORRES label="Lab Result" core=Exp` or
`"--DECOD:Synonym Qualifier"`.

### YAML sidecar (`#library-include`)

For larger metadata payloads, point at a YAML file in the **same directory**
as the `.cdt` (resolved as a classpath sibling when loaded from resources):

```
#library-include CDISC-CG0219-library.yaml
```

The sidecar mirrors the directive grammar one-to-one (every node optional):

```yaml
standard: sdtmig
version: "3-4"                 # quote so it stays a string
published-ct-packages: [ sdtmct-2023-12-13 ]
custom-domains: [ ZZ ]
domains:
  LB:
    required-variables: [ STUDYID, DOMAIN, USUBJID, LBSEQ ]
    expected-variables: [ LBTEST ]
    column-order:       [ STUDYID, DOMAIN, USUBJID ]
    model-column-order: [ STUDYID, DOMAIN ]
    dataset-class: FINDINGS
    dataset-metadata: { structure: "One record per lab test per visit" }
    variables:        [ { name: LBORRES, role: Result, label: "My Label" } ]
    model-variables:  [ { name: "--DTC", role: Timing } ]
    variable-metadata:
      LBORRES: { label: "My Label", simpleDatatype: Char, core: Exp }
codelists:
  C66742:
    terms: [ Y, N, U ]
    extensible: false
    term-mappings: { Y: "Yes", N: "No" }
    term-ccodes:   { Y: C49488, N: C49487 }   # mirrors #library codelist-term-ccodes
    ccode: C66742                             # mirrors #library codelist-meta ccode=
    pref: "No Yes Response"                   # mirrors #library codelist-meta pref=
```

Unknown keys are rejected (typos fail loudly). When a scenario has both a
sidecar and inline `#library` lines, the **sidecar is applied first and inline
directives override it per key, regardless of line order**. `#library-include`
is input-only: writing a scenario back out (`RuleTestCdt.toString`) flattens it
to inline `#library` directives.

### Running against real CDISC Library metadata (`#library-ref`)

The two modes above build a *synthetic* in-memory provider. Alternatively, a
scenario can run against the **real CDISC Library metadata, as held in our
unified metadata store**, for a given standard and version — useful for checking a rule against actual published metadata rather
than hand-curated values.

```
#!RuleTest
#test CDISC-AD0200 expect=violation domain=ADSL
#note "AGE declared Char but real ADaM-IG 1-3 Library has Num -> violation"
#library-ref standard=adamig version=1-3
dataset ADSL
col STUDYID type=Char
col USUBJID type=Char
col AGE     type=Char label="Age"
---
CDISCPILOT01 | 01-701-1015 | 56
```

Grammar (may span several `#library-ref` lines; `ct=` and `product=` repeat and accumulate):

```
#library-ref standard=<id> version=<id> [ct=<pkgId> ...] [product=<adam-product> ...] [substandard=<id>] [companion=none]
```

- `standard` and `version` are **required**; `standard`, `version` and `ct` are
  the only inputs that reach the Library.
- `substandard` is the **TIG leg** (`PLAN-engine-tig-standard-runs` TX-D9): **required** on a
  `standard=tig` ref and one of `sdtm`, `send`, `cdash`, `adam`; a parse error on any other
  standard. `#library-ref standard=tig version=1-0 substandard=send` binds the leg's own product
  `standards/tig/1-0/send` through the leg family's binding (the SDTM and SEND legs as SDTM, the
  CDASH leg as CDASH, the ADaM leg as ADaM with the companion the `TIG-ADAM` package declares), the
  leg's CT roots, and the rule from the leg's package `rules-<family>-tig-<leg>-1-0` — exactly as a
  validation run of that leg's package. A scenario that also gives `#run-product tig/1-0/<leg>`
  must name the same leg (parse error otherwise). `product=` extends the ADaM leg only.
- **An ADaM ref runs with the companion SDTM product its package declares** — exactly as a
  validation run does (`PLAN-corej-engine-followups-0e` D11). The corpus hands the runner its
  packaging (`rules-src/package-standards.json`, `companionByVersion`: ADaMIG 1-3 → SDTMIG 3-4,
  …); the scenario's provider is built over the ADaM product **and** the companion, and the
  companion is wrapped in through the same `CompanionSdtmDefaults.wrap` production uses
  (`CompanionDomainsProvider`: `standard_domains` and the carried-over variable lookup answer from
  the companion, everything else from the ADaM product). So a `standard_domains` rule or a
  carried-over label rule (`COREJ-ADAM-0071`) is **evaluated** under `#library-ref
  standard=adamig`, where it used to SKIP silently. A companion the store lacks is logged and not
  wrapped, as in production. `companion=none` opts a scenario out — it then runs on the bare ADaM
  product, the R10 no-companion SKIP path (the way to pin that path). The companion itself can
  never be named in a scenario: it is packaging data, one source of truth.
- **`product=` adds an ADaM metadata product** beside the IG, the way `--metadata-products`
  does in a validation run (`PLAN-feature-cdt-multi-product-library-ref`): e.g.
  `#library-ref standard=adamig version=1-1 product=adam/adam-adae-1-0`. The declared order is
  `[standard=/version=] + [product=, in written order] + [the packaging's companion]`; the
  `standard=` / `version=` product keeps every other role (the rule package, the report's
  conformance). A key is written as `#run-product` writes it — `adam/<id>` (or `tig/<v>/adam`),
  lower case, a leading `standards/` stripped; a bare id that starts with `adam` (`adam-adae-1-0`)
  reads as `adam/<id>`. Parse errors, each naming the line: `product=` on a ref whose `standard`
  is not ADaM, a key that is not an ADaM-family product (`sdtmig-3-4`, `adam/adamct-…`), the
  primary product itself, the same key twice. ⚠ Declaring an occurrence product
  (`adam-adae-1-0`) turns the inference of the IG generation's OCCDS product off, exactly as in
  production: under it a dataset that is not SubClass ADVERSE EVENT has no occurrence structure.
- `useCase` / `defineVersion` are **not** `#library-ref` keys — neither is a Library input. The run's
  use case has its own directive, `#use-case <CODE>` (works with `#library` too).
- **Mutually exclusive** with `#library` / `#library-include` (mixing is a parse
  error).
- The study side is empty, so the verdict is judged against the real Library
  products (IG / Model / pinned CT) plus the scenario's own declared columns and
  data — no define.xml enrichment.

**Configuration comes from the environment, never the file** (no secrets or
machine-local paths are committed):

| Variable | System property | Purpose | Default |
|----------|-----------------|---------|---------|
| `CDISC_METADATA_STORE` | `cdisc.metadata.store` | our unified metadata store (one zip); used only when it names an existing file | the store `MetadataStoreFixture` seeds for the build (`target/metadata-store/store.zip`, from the pickle corpus `CDISC_PICKLE_CACHE_DIR` or `-Dcdisc.pickle.cache.dir` names) |

No API key is involved: the resolver (`ScenarioLibraryResolver`) builds the provider from the
store, which is what the product evaluates against. `ScenarioLibrarySupport` picks the store
**once per JVM** — the configured one when it names an existing file, else the fixture store — and
hands it to `ScenarioLibraryResolver.resolve(LibraryRef, StoreMetadataProviderFactory)`
explicitly; nothing sets a system property. ⚠ Until 2026-09-28 the corpus build set neither
variable, so both `#library-ref` scenarios skipped on every run
(`PLAN-cdisc-library-access-cleanup` D1).

**Skip behaviour** — a `#library-ref` scenario is *skipped* (not failed) at one of two gates, both
before the rule runs; a store that serves the product but not the rule's request **fails** it (the third
gate below):

1. **Before the rule runs** (`ScenarioLibrarySupport.resolveOrSkip`): there is no store (none
   configured, and the fixture cannot seed one because neither `CDISC_PICKLE_CACHE_DIR` nor
   `-Dcdisc.pickle.cache.dir` names the pickle corpus); or the
   store cannot be opened; or it does not hold the referenced product (IG / declared ADaM
   product) — `resolve()` answers empty. The skip message names which. The product is checked
   **before** the `ct=` pins below, so a store without the product skips rather than fails.
2. **Before the rule runs, for every `product=`** (`ScenarioRunner.resolveLibrary`,
   `PRODUCT_NOT_SERVED`): the primary is checked first (when both are missing the skip names
   it), then each extra product in order; the first one the store lacks stops the scenario,
   and the message names that product.
3. **After the rule ran — a FAIL, not a skip** (`ScenarioRunner.judge`, `VERDICT`;
   `PLAN-corej-engine-coverage-gaps` EG-D3): the provider was built but the rule reported `SKIPPED`
   **because the store could not serve what it asked** (`SkipReason.storeUnservable()`, the engine's
   `STORE_UNSERVABLE` cause: a codelist the bound CT lacks, no Library metadata, a Library that could
   not be consulted, a store that answered nothing for a resolved question). An `expect=violation`,
   `noViolation` or `executionError` scenario **fails**, and the message names the request and the pin:
   *"… declares expect=noViolation but the metadata store serves sdtmig 3-4 (ct=…) and not what the rule
   asked, so the rule never executed: SKIPPED: Rule skipped — library returned no data for codelist_terms
   — … pin the skip: declare 'expect=skipped' with #expect-skip-reason "library returned no data for
   codelist_terms" …"*. Until EG-D3 this skip aborted the scenario (`REF_NOT_EXECUTED`, a JUnit SKIP), so an
   unpinned scenario passed the build while exercising nothing. `REF_NOT_EXECUTED` is no longer a SKIP, and
   no outcome after the rule ran is (EG-C8). An `expect=skipped` scenario is judged as declared: its skip is
   the contract under test, and `#expect-skip-reason` pins which request went unanswered. A rule SKIPPED by
   its own gates — its `Requirements`, its precondition, its levels, an expansion, a Library read whose
   input resolved nothing to ask — ran on data the store served and is judged the same way: an
   `expect=violation` / `noViolation` scenario fails, naming the gate (`PLAN-engine-limits-unowned`
   EL-R1). A rule that ERRORED is judged, not skipped.

A **missing CT package is neither**: the store factory substitutes an empty package for it (a
`WARNING` in the log; an ADaM ref's `sdtmct` fallback is dropped instead) and the rule runs
against no terms of that package. The harness therefore
**fails** a scenario whose `ct=` pins a package the store does not hold, rather than letting it
pass against empty CT. A store of another FORMAT version also fails the scenario instead of
skipping it. And `LibraryRefScenariosExecuteTest` fails the build if any `#library-ref` scenario
skips while the fixture store exists.

In CI, which seeds the fixture store, both scenarios therefore RUN. Any CT-dependent scenario
must pin a specific `ct=` package id for reproducibility.

Round-trips: writing a `#library-ref` scenario back out
(`RuleTestCdt.toString`) re-emits the `#library-ref` line, one ` product=<key>` per extra
product after the `ct=` keys, each in its canonical form (a bare id is written back as
`adam/<id>`).

### Example: a Library variable-label check

`adam/CDISC-AD0709/CDISC-AD0709-invalid-ADSL.cdt` — `AGE` carries the wrong label
versus the Library's `"Age"`, so the rule fires:

```
#!RuleTest
#test CDISC-AD0709 expect=violation domain=ADSL
#note "AGE label 'Wrong Label' != Library label 'Age' -> violation"
#library standard=adamig version=1-3
#library variable-metadata ADSL AGE label="Age" simpleDatatype=Num
dataset ADSL
col STUDYID type=Char label="Study Identifier"
col USUBJID type=Char label="Unique Subject Identifier"
col AGE     type=Num  label="Wrong Label"
---
CDISCPILOT01 | 01-701-1015 | 56
```

## Full example: multi-type, with labels and formats

```
# CDISC-AD0361 invalid: ASTDT > AENDT should fire
dataset ADLBC class=BDS label="Lab Chemistry"

col STUDYID  type=Char  length=15  label="Study Identifier"
col USUBJID  type=Char  length=20  label="Unique Subject Identifier"
col PARAMCD  type=Char  length=8   label="Parameter Code"
col ASTDT    type=Date              label="Analysis Start Date"
col AENDT    type=Date              label="Analysis End Date"
---
S01 | 01-001 | ALB | 2020-03-15 | 2020-02-01
S01 | 01-001 | ALB | 2020-01-10 | 2020-01-20
```

At a glance the reviewer sees:
- Row 1: start 2020-03-15 > end 2020-02-01 → should fire
- Row 2: start 2020-01-10 < end 2020-01-20 → should not fire

## Forward compatibility

Unknown attributes on `dataset` or `col` lines are silently ignored.
This lets you add new attributes to `.cdt` files without breaking the
existing parser:

```
col RACE type=Char origin=Assigned mandatory=true codelist=C74457
```

Today, only `type`, `label`, `length`, `format`, and `codelist` are
interpreted. `origin` and `mandatory` are ignored but preserved in the file
as documentation.

## Error messages

Parse errors include file path and line number:

```
net/cumba/corej/core/ruletestsuites/cdisc/CDISC-AD0117/invalid-ADLBC.cdt:5:
expected 'col ...' or '---' separator, got: colPARAMCD type=Char
```

## Loader API

See `net.cumba.corej.ruletest.cdt.CdtLoader`:

```java
// From classpath
OverlayDataTable table = CdtLoader.loadResource(
    "net/cumba/corej/core/ruletestsuites/cdisc/CDISC-AD0117/CDISC-AD0117-valid-ADLBC.cdt");

// From a String (useful for inline test cases)
OverlayDataTable table = CdtLoader.parse(content, "sourceName");
```

The loader returns `net.cumba.datatable.view.OverlayDataTable` (from `cumba-datatable`, the API jar, since MQ13) and
needs nothing beyond that.
