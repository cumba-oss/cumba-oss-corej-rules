# Grouping

<!-- Grounded: GroupingSpec.java — Variables (ordered, -- resolved at execution time),
     keep_missings (null = engine default = DROP at the rule-level surface; the intended
     direction is true), the deliberate PascalCase/snake_case split, the retired flat
     Grouping_Variables: key (a load error, PLAN-language-retirements R1);
     RuleRunner.executeGroupedQualified + RulePackageLoader.checkQualifiedGroupMembers — a
     qualified member, PLAN-rprfdy-offset-tp-join C3. -->

`Grouping` changes the **unit of evaluation** from the row to the group.

```yaml
Grouping:
  Variables: ["USUBJID", "PARAMCD"]
Check:
  expression: '...'
```

Without it, the check runs once per row and each true row is a finding. With it, the rows are
partitioned by the listed columns and the check answers a question about each partition.

Reach for it when the requirement is about a *set* of records rather than a record: *"a subject
must have exactly one baseline per parameter"*, *"visits must not overlap within a subject"*.

## `Variables` — the grouping key

```yaml
Grouping:
  Variables: ["USUBJID", "PARAMCD"]
```

The columns whose combined value defines a group, **in declared order**. The `--` domain-prefix
placeholder is resolved against the dataset in hand, exactly as elsewhere.

> **Order the key from coarse to fine.** `["USUBJID", "PARAMCD"]` reads as *"per subject, per
> parameter"*, which is how the requirement was almost certainly stated.

## A qualified member — grouping by a joined value

A grouping key can be a value the rule reads **through a join**. Written qualified, it names the
`Match_Datasets` entry it comes from:

```yaml
Match_Datasets:
- Name: "DM"
  Keys: ["USUBJID"]
Grouping:
  Variables: ["DM.RPATHCD", "RPHASE"]
```

Each evaluated row is grouped by the `RPATHCD` of **its own bound `DM` record** and its own
`RPHASE` — per trial path, per repro phase, although the primary dataset carries no `RPATHCD`.

- **The qualifier names an entry of the same rule** — any declared entry: an ordinary keyed join,
  a `left` one, a `Child: true` parent, a `RELREC` related domain or a `SUPP--` entry. The member
  reads that entry's column on the rule's one evaluation table (an unmatched `left` row reads the
  column's type default). A qualifier naming no entry is a **load error**, and so is a `--` or `&`
  wildcard inside a qualified member.
- **It is a key component like any other.** [`keep_missings`](#keep_missings--rows-whose-key-is-missing)
  applies to it: by default a group whose key carries a blank or missing value — a blank
  `DM.RPATHCD` included — is dropped; with `keep_missings: true` it stays, and `""` and each
  missing value form groups of their own.
- **An absent one is dropped like a plain one.** A grouping column the rule cannot read — a plain
  one the dataset lacks, or a qualified one with no `DM` dataset in the study or `DM` without
  `RPATHCD` — partitions nothing and is left out of the key. Declare `DM.RPATHCD` in
  [`Requirements.Variables.All`](requirements.md) if the grouping means nothing without it, and
  such a study **skips** the rule instead.
- **The finding carries it.** A group's reported key and its unit include the joined value, so two
  paths' groups report two keys.
- **Copies are records.** If the join is not one-to-one per record — `DM` carrying a subject twice,
  on two paths — the join copies the record first, and each copy lands in the group of its **own**
  `DM` record. Groups are then judged over the copies.

The same qualified spelling joins a key through an earlier entry in
[`Match_Datasets`](joins.md#a-qualified-key--joining-through-an-earlier-entry) and keys a grouped
function's [`group=`](../reference/functions.md#qualified-group-members) — where, when the two sides
carry different names, the member is written sided, `group=[{left: ACTARMCD, right: ARMCD}]`
(a `domain=` grouped function only; the rule-level `Grouping` has no other side). A sided left
side may itself be qualified — `{left: RELSPEC.PARENT, right: BEREFID}` keys the record by a value
of its joined RELSPEC record ([the two-hop key](../reference/functions.md#qualified-group-members)).

## `keep_missings` — rows whose key is missing

```yaml
Grouping:
  Variables: ["USUBJID", "PARAMCD"]
  keep_missings: true
```

A row can have a [missing value](../semantics/values-and-missing.md) in a grouping column. This
decides what happens to it:

- **`true`** — the row stays, folded into a group under the blank key.
- **`false`** — the row is dropped, along with its whole group.
- **absent** — the engine default, which at this surface is **drop**.

> ⚠ **The default drops those rows, and that is rarely what a requirement means.** A missing value
> is a valid value of a variable, so rows with one usually belong in the population. The default
> is conservative rather than correct — it exists so that adding the block to an existing rule
> moves no findings.
>
> **Decide it explicitly.** If the rule is about completeness, a row with a missing key is very
> likely the one you wanted to catch, and the default silently removes it.

> ⚠ **Not to be confused with the `missing_values` keyword argument**, which governs a different
> axis entirely: how a missing *input* affects a *function's result*. This one governs whether a row
> takes part in a group at all.

## Casing

`Variables` is PascalCase and `keep_missings` is snake_case, in the same block. That is
deliberate and follows the corpus convention: **structural keys are PascalCase**
(`Scope`, `Domains`, `Include`, `Variables`), **parameters are snake_case** (`keep_missings`,
`value_is_literal`, `missing_values`).

It is not a typo. Do not "correct" it.

## The retired flat form

`Grouping_Variables: ["USUBJID"]` is retired (2026-10-25): it fails the rule's load naming the
block — *"retired rule field 'Grouping_Variables': write the block Grouping: {Variables: […]} (the
same grouping key)"*. The `Grouping` block is the one shape: it is the only form that can carry
`keep_missings`.

## Comparing groups with each other

`Grouping` judges each partition on its own. When the requirement compares one group's *set* with
another's — *"no two `POOLID`s may pool the same set of subjects"*, *"no two `NHOID`s may carry the
same taxonomy"* — write the check with
[`is_not_unique_member_set`](../reference/functions.md#is_not_unique_member_set) instead, without a
`Grouping` block:

```yaml
Check:
  expression: 'is_not_unique_member_set(members=[USUBJID], group=[POOLID])'
```

Every row of each group whose member set another group shares is a finding; a subject listed in
two different pools is not (the sets differ). A row repeated inside one pool is a different defect
— `not is_unique_set([POOLID, USUBJID])`.

## Ordering inside a group — a text key that holds numbers

The functions that order a group's rows — [`is_last_in_group`](../reference/functions.md#is_last_in_group),
[`sequence`](../reference/functions.md#sequence), [`is_sorted_by`](../reference/functions.md#is_sorted_by),
[`has_next_corresponding_record`](../reference/functions.md#has_next_corresponding_record) and
[`empty_within_except_last_row`](../reference/functions.md#empty_within_except_last_row) — take
their order from a `by=` sort key. A character key of numeric text (`VISITNUMC` = `"9"`, `"10"`)
orders numerically in four of them, because the key is classified over its cells, but **as text**
in `is_last_in_group` (`"10"` < `"9"`), which orders by the column's type; and a **mixed** key
(`"9"`, `"10"`, `"UNS"`) is text everywhere. Write the key `num(COL)` to order by the number:

```yaml
Check:
  expression: 'is_last_in_group(by=num(VISITNUMC), group=[USUBJID]) and empty(VSSTRESC)'
```

Each cell is converted as [`num`](../reference/functions.md#num) converts it: `"10"` follows `"9"`,
`"5"` and `"5.0"` are one number, and a cell that does not convert (`"UNS"`, `""`) is a missing —
below every number in `is_last_in_group`, placed by `nulls=` in a descriptor
(`by=[asc(num(VISITNUMC), nulls="last")]`) elsewhere. The finding still reports the cell's own text.

## What grouping does not do

**It does not filter.** Every row still participates unless `keep_missings` removes it or the
check excludes it. Grouping changes the question's unit, not its population.

**It does not make a rule cross-dataset.** Groups are formed within the dataset in hand. To reach
another dataset, [join](joins.md) it — a joined value can then be a grouping key, written
[qualified](#a-qualified-member--grouping-by-a-joined-value); the groups are still formed over the
evaluated rows.

---

**Next:** [Wildcards and expansion](wildcards.md) — one rule over many variables.
