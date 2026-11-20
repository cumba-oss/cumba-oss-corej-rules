# Scenarios

<!-- Grounded: src/test/resources/net/cumba/corej/core/ruletestsuites/README-CDT.md — the format
     spec: prelude directives, the four expect= verdicts and why `skipped` / `executionError`
     exist, #expectViolationCount / #expectViolationAt, #library / #define-xml / #dictionaries,
     #runLevel, the structure= / subclass= shorthands, cdash_scenario= (ScenarioScopeGate
     .describeScenarioMismatch, CdashPlacement), and the table of which requirement a
     `skipped` scenario can be built on. File naming taken from the fixture tree. -->

A rule without a scenario is an assertion. A scenario is a small dataset plus the verdict you
expect, and it is the only thing that will tell you — or the next person — that the rule still
does what it says.

Scenarios are `.cdt` files: the data written out where a reviewer can read it, rather than built
up in code. Every directive, with its syntax and the constraints the parser enforces, is in the
[scenario directive reference](../reference/scenario-directives.md).

## The shape

```
#!RuleTest
#test CDISC-CG0270 expect=noViolation domain=TS
#note "Row 1 a valid period; row 2 the explicitly allowed empty TSVAL; row 3 a non-duration value under a different parameter, so outside this rule's condition."
#library standard=sdtmig version=3-4
dataset TS label="Trial Summary"
col STUDYID  type=Char label="Study Identifier"
col DOMAIN   type=Char label="Domain Abbreviation"
col TSPARMCD type=Char label="Trial Summary Parameter Short Name"
col TSVAL    type=Char label="Parameter Value"
---
CDISCPILOT01 | TS | AGEMAX | P80Y
CDISCPILOT01 | TS | AGEMAX |
CDISCPILOT01 | TS | AGEMIN | 18Y
```

`#!RuleTest` first, then the prelude directives, then the dataset and its columns, then `---`, then
pipe-delimited rows in column order. Comments start with `#` and blank lines are allowed.

Files live beside the rule they test, one directory per rule:

```
src/test/resources/…/ruletestsuites/cdisc/CDISC-CG0270/
    CDISC-CG0270-valid-TS.cdt
    CDISC-CG0270-invalid-TS.cdt
```

The name says what the scenario is *for* — `-valid-`, `-invalid-`, or the shape it exercises.

## The four verdicts

`expect=` asserts the rule's **execution state** and its violations together:

| `expect=` | the rule must | and |
|---|---|---|
| `violation` | have **executed** | fired at least once |
| `noViolation` | have **executed** | not fired |
| `skipped` | **not** have executed | — |
| `executionError` | have **failed** | — |

> ⛔ **`skipped` and `executionError` exist because `noViolation` asserted nothing for them.** A
> skipped rule reports zero violations and is indistinguishable from one that ran and found
> nothing; so is a rule that errored. A scenario written as `noViolation` for either case passes
> while exercising **nothing** — and keeps passing after you tighten a requirement or trim the
> column it needed.

`violation` and `noViolation` now fail with the engine's own **skip reason** when the rule does not
run, and with its **error message** when it errored. So a scenario that quietly stops running tells
you.

On a primary dataset **outside the rule's scope** the rule never runs, so only `expect=skipped`
passes there; `violation`, `noViolation` and `executionError` fail the scenario (`SCOPE`).

### `skipped` scenarios are built by withholding

A `skipped` scenario proves a requirement is real. What you withhold depends on the facet:

| the requirement | the scenario withholds |
|---|---|
| `Variables.All` | one listed column — every entry must be present |
| `Variables.Any` | **all** listed columns; withholding one is not enough |
| `Variables.None` | nothing — it **adds** a listed column |
| `Variables.All_Or_None` | **one** entry of a group, keeping the others — withholding the whole group is the all-absent case, which runs |
| `Datasets` | the whole `dataset` block for that name |
| `Scope.Domains.Include` | the whole dataset the scope names, declared with [`#absent`](../reference/scenario-directives.md#absent) |

### A dataset the scope names and the study lacks: `#absent`

A rule scoped to `EX` cannot run in a study with no `EX`. Pointing `domain=` at another dataset
proves nothing by itself: the rule is skipped there because that dataset is out of its scope, and
the scope's mismatch text says so whether or not the study holds `EX`. `#absent EX` asks for the
evidence instead, the engine's **absence record**: the *Skipped Rules* entry a run writes for an
explicitly named dataset the study does not hold.

```
#!RuleTest
#absent EX
#test COREJ-SDTM-5000 expect=skipped domain=DM
#expect-skip-reason "dataset EX is not in the study"
```

What the harness judges, and what it never judges:

- It computes the record with the function a validation run uses, on the scenario's datasets, its
  `#define` metadata and its `#use-case`, and PASSes only if every `#absent` name has an entry
  whose reason contains the `#expect-skip-reason` text. With several names, the one text must
  occur in **each** entry.
- The `domain=` dataset's scope text is **never** evidence. A name with no entry fails the
  scenario and lists what the record holds.
- The `domain=` dataset must be outside the rule's scope, so the rule is not run on it, as in
  production. If the rule's scope admits it, the scenario fails: write the scenario on a dataset
  the scope excludes.
- No entry is written for `ALL`, a `--` wildcard, a class, a name the rule's `Exclude` matches,
  a dataset the study holds as a split (`QS1` + `QS2` for `QS`) or as a reference dataset, or a
  rule the run's use case excludes.

## Writing a scenario that proves something

**Write both directions.** A `violation` scenario and a `noViolation` scenario. One alone tells you
the rule can fire, or can stay quiet, but not that it distinguishes.

**Put the near-miss in the `noViolation` file.** Data the rule *nearly* catches is what proves it
is not too broad:

```
CDISCPILOT01 | TS | AGEMIN | 18Y
```

`18Y` is malformed — and must **not** be reported, because its parameter is not `AGEMAX`. A
scenario built only from data the rule ignores proves nothing; one built from data it nearly
catches proves a great deal.

**Cover the shapes this guide warns about**, where they apply to your rule: a blank cell against a
[missing](../semantics/values-and-missing.md) one, a
[partial date](../semantics/comparison.md#dates-and-times--the-hull-rule), an
[absent column](../semantics/absent-columns.md), a
[zero-row dataset](../semantics/zero-rows.md). Each of those is a case where a rule can silently
do the wrong thing, and a scenario is the only place it becomes visible.

## Sharpening the assertion

`expect=violation` says the rule fired. Often you want to say *where*, and *how often*:

```
#expectViolationCount 2
#expectViolationAt row=3 severity=ERROR TSPARMCD=AGEMAX
```

`#expectViolationCount` pins the number of findings; `#expectViolationAt` pins one location, and
optionally the [check level](../authoring/the-check.md#the-severity-ladder) it fired at.

> **Reach for these when the count is the point.** A rule that should fire once per subject and
> fires once per row still passes a bare `expect=violation`.

## Supplying metadata

A rule that reads metadata needs it supplied, or it will skip:

| directive | gives the rule |
|---|---|
| `#library standard=sdtmig version=3-4` | inline CDISC-Library metadata |
| `#library-include <file.yaml>` | the same, from a sidecar |
| `#library-ref standard=… version=… [product=adam/<id> …]` | a **real** CDISC Library; `product=` adds extra ADaM products after the IG |
| `#define-xml <file.xml>` | a **real** Define-XML sidecar — serves `define_*` and `define_vlm_*` |
| `#dictionaries dummy` | the checked-in dummy external-dictionary bundle |
| `#codetable <ID> edition=… domain=… key=… value=… codelist=… terms=…` | one CDISC codetable pairing, served to [`codetable_terms`](../reference/functions.md#codetable_terms) — needs `#library-ref` |

> ⚠ **A `#library-ref` the store cannot answer fails the scenario.** With no store, or a store
> that does not hold the referenced product, the scenario cannot run and is skipped. But when the
> store serves the product and the rule is skipped because the store cannot answer **what it
> asked** — a codelist the bound CT (`ct=`) does not hold, a field table the CDASHIG does not
> publish — an `expect=violation`, `noViolation` or `executionError` scenario **fails**, naming the
> request (*"… declares expect=noViolation but the rule never executed: a library request was
> answered with nothing usable while the metadata store serves sdtmig 3-4 (ct=sdtmct-2024-03-29): …"*).
> It used to be skipped, so it passed the build while exercising nothing. If the skip is right (the
> store lacks what was asked, or the scenario's own data leaves the request without an answer), pin
> it: `expect=skipped` with `#expect-skip-reason "<substring>"`, the substring the failure quotes
> (e.g. `"library returned no data for codelist_terms"`); otherwise bind a `ct=` or `product=`, or
> give the scenario data, that answers it.

`#runLevel <LEVEL>` sets the run's severity threshold — the weakest check level the scenario
evaluates.

`#collected-dates key=value …` declares the study's collected-date convention for the scenario's
run, as the command line's `--date-month-names` / `--date-layout` / `--date-unknown-token` do:
`month-names=ENE,FEB,…,DIC` (one table of twelve names, January first; repeat the key for a second
language), `layout=DD.MM.YYYY` (repeatable), and `day=` / `month=` / `year=` (that part's
unknown-part tokens, comma separated; empty declares none). A scenario without it is an
**undeclared** run, as a data browser run with blank collected-date fields: the house convention, and a rule that reads
[`collected_date_convention`](../reference/functions.md#collected_date_convention) is skipped.
A declaration the engine refuses (eleven names, a name naming two months, `layout=DD-MM-YY`) is
the scenario's load error.

### Codetables

A rule that reads [`codetable_terms`](../reference/functions.md#codetable_terms) is judged only when
the scenario declares the codetable pairings it needs, one `#codetable` line per pairing, after a
`#library-ref` that binds a CT (the key values below are invented; a codetable's own pairings never
appear in an example):

```
#library-ref standard=sdtmig version=3-4 ct=sdtmct-2026-03-27
#codetable DD edition=2023-06-30 domain=DD key=DDTESTCD value=XXTEST2 codelist=C66742 terms=N,U,Y
#codetable DD edition=2023-06-30 domain=DD key=DDTESTCD value=XXTEST3 codelist=C127262 terms=*
#codetable SC edition=2026-03-27 domain=SC key=SCTESTCD value=XXTEST5 codelist=C66781 terms=DAYS,WEEKS role=unit
```

- `value=` is the key tuple, one value per `key=` variable in the same order; `terms=` the listed
  terms, or `*` for the whole codelist of the bound CT. A list holding a space is quoted as a whole
  (`terms="MARRIED,NEVER MARRIED"`, `value="XXCAT 1.1",XXTEST4`); a term holding a comma is quoted on
  its own inside the quoted list (`terms="\"Q AXIS, LEFT AXIS DEVIATION\",NORMAL"`).
- `<ID>` is one of `CV DD EG GF GI IG MK ONCOLOGY RE RP SC SR SS TS UR VS`.
- `role=` is `result` (the default), `unit`, or `unclassified` (never answered; it empties its tuple).
- The lines **replace** the store's codetables for the scenario. Without any line the store has
  none, and the rule is **skipped** (not seeded).
- ⚠ The edition in force is the newest one dated **on or before the bound CT** (`ct=`): an edition
  dated after it leaves the rule **skipped**. So declare an edition no later than the `ct=` date to
  have the rule judged, and pin the later one with an `expect=skipped` case.
- ⚠ Only a pairing with a **non-extensible** codelist of the bound CT is judged; an extensible one
  answers the empty list. A firing case needs a non-extensible pairing (NY, C66742).
- ⚠ A `#library-ref` scenario that expects `violation` / `noViolation` but whose rule is skipped
  for a codetable reason **fails**: the `#codetable` lines and `ct=` are the scenario's own input, so a
  forgotten line, a misdated edition or a codelist the CT lacks is a fixture error. Pin an
  `expect=skipped` case's arm with `#expect-skip-reason "<substring>"` — `"is dated on or before the
  bound CT"` for an edition after `ct=`, `"no codetables are seeded"` for no line at all.

### ADaM structure and subclass

`Scope.Data_Structures` and `Scope.Subclasses` are normally **detected from the data**. Where a
scenario needs to state them, `structure=` and `subclass=` on the dataset header add the declared
tier, using shorthands:

| shorthand | means |
|---|---|
| `ADSL` | `SUBJECT LEVEL ANALYSIS DATASET` |
| `BDS` | `BASIC DATA STRUCTURE` |
| `OCCDS` | `OCCURRENCE DATA STRUCTURE` |
| `OTHER` | `ADAM OTHER` |

> ⚠ **These shorthands are the scenario format's, not the rule language's.** A rule's
> [`Scope.Data_Structures`](../authoring/scope.md#data_structures-and-subclasses--the-adam-axes)
> takes the **full** token and rejects `BDS` at load. The two vocabularies look alike and are not
> interchangeable.

### CDASHIG scenario

A rule scoped by [`Scope.Scenarios`](../authoring/scope.md#scenarios) runs only on a dataset placed
in one of its scenarios. A scenario places its dataset in one of two ways, exactly as a validation
run does:

- **by declaration** — `cdash_scenario=` on the dataset header, the store's exact name, quoted:

  ```
  dataset EG cdash_scenario="Central Reading with Investigator Assessment"
  ```

- **by its columns** — with a `#library-ref` binding a CDASHIG, a dataset carrying every field that
  tells the scenario apart (for that EG scenario: `EGEVAL`, `EGMHNO`, `EGAENO` and
  `INTP_EGORRES`) is placed without a declaration.

A dataset that is neither declared nor inferable is out of scope, so the scenario needs
`expect=skipped`, as for every other scope axis. Without a `#library-ref` there is no CDASHIG
roster: a declaration is then taken at its word, and an undeclared dataset is out of scope. With
one, a declared name its roster lacks fails the scenario, whatever its `expect=`, as a validation
run aborts on it; pin the scope gate a skipped scenario expects with `#expect-skip-reason`.

### Decode charset

`extract_metadata("encoding")` / `("encoding_source")` ([functions](../reference/functions.md#extract_metadata))
report the charset a reader decoded the dataset with. A scenario is a `.cdt` file, UTF-8 by the format, so it reports
`UTF-8` / `FORMAT` unless the dataset header says otherwise — the way to simulate, say, an XPT read as latin1:

```
dataset AE class=EVENTS Encoding=ISO-8859-1 EncodingSource=CONFIGURED
```

- a declared `Encoding=` wins, with the declared `EncodingSource=`, else `DECLARED`;
- without `Encoding=`, the scenario reports `UTF-8` / `FORMAT`;
- an `EncodingSource=` without an `Encoding=` is dropped — the two keys are one unit.

## One word on `ERROR`

The word means two different things in this format, one line apart:

| spelling | what it is |
|---|---|
| `#expectViolationAt severity=ERROR` | the level a violation **fired at** — the rule ran and found something |
| `#runLevel ERROR` | the run's threshold — which levels are evaluated at all |
| `expect=executionError` | the rule **could not run** |

The verdict is spelled `executionError` rather than `error` deliberately, and `expect=error` is
**not accepted at all** — the parser rejects it and names `executionError`, rather than guessing
which of the three you meant.

---

**Next:** [Self-review](self-review.md) — what to check before proposing the rule.
