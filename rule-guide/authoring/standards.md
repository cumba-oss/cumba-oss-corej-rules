# Standards and release

<!-- Grounded: Authority.java (Organization, Standards, Rule_Ids), AuthorityStandard.java (Name,
     Version, Substandard, References), Reference.java (Origin, Version, Rule_Identifier,
     Citations — lifted to the docs sidecar in the authored split), RuleIdentifier.java
     (Id, Version). Authored key is `Standards:`; the shipped package spells it `Authorities`. -->

`Standards` says which standards the rule belongs to, and under which identifier in each. It is
what decides **where the rule ships** — a rule missing a standard is a rule nobody receives.

```yaml
Standards:
- Organization: "CDISC"
  Standards:
  - Name: "SDTMIG"
    Version: "3.4"
    References:
    - Origin: "SDTM and SDTMIG Conformance Rules"
      Rule_Identifier:
        Id: "CG0270"
        Version: "1"
      Version: "2.0"
```

## The three levels

**Organisation** — who publishes the standard. One rule may belong to several: a requirement that
CDISC and PMDA both state is one rule with two organisation entries, not two rules.

| field | is |
|---|---|
| `Organization` | `CDISC`, `FDA`, `PMDA` — or `COREJ` for this project's own rules ([below](#corej-rules)) |
| `Standards` | the standards of that organisation this rule belongs to |
| `Rule_Ids` | identifiers at organisation level, where the organisation numbers rules itself |

**Standard** — which standard, and which version of it.

| field | is |
|---|---|
| `Name` | `SDTMIG`, `SENDIG`, `ADaMIG`, … |
| `Version` | `3.4`, `1.3`, … — a string, not a number |
| `Substandard` | a narrower standard within that one, where there is one |
| `References` | what ties this rule to the published rule list |

**Reference** — the published rule this one implements.

| field | is |
|---|---|
| `Origin` | the document the rule list comes from — `SDTM and SDTMIG Conformance Rules` |
| `Version` | the version of **that list**, not of the standard — `2.0` |
| `Rule_Identifier` | `Id` and `Version` of the published rule — `CG0270` version `1` |

> ⚠ **Three different `Version` fields sit within a few lines of each other**, and they mean
> different things: the version of the *standard* (`3.4`), the version of the *rule list* (`2.0`),
> and the version of the *published rule* (`1`). Getting them crossed is the easiest mistake in
> this block, and nothing detects it — the rule still loads, still runs, and is filed under a
> standard version it does not belong to.

## One rule, several versions

Most rules belong to several versions of the same standard:

```yaml
Standards:
- Organization: "CDISC"
  Standards:
  - Name: "SDTMIG"
    Version: "3.4"
    References: [ ... ]
  - Name: "SDTMIG"
    Version: "3.3"
    References: [ ... ]
  - Name: "SDTMIG"
    Version: "3.2"
    References: [ ... ]
```

Each version listed is a version the rule will be **offered to**. Listing one it does not apply to
ships a rule that will report findings a sponsor on that version should never see; omitting one it
does apply to silently withholds the check from those sponsors.

> **List a version only if you have checked the guidance for that version.** Each one gets its own
> [citation](provenance.md#the-docs-file--citations), and if the wording of the requirement
> changed between versions, the check has to be right for all of them — or the rule has to be
> split.

## `COREJ` rules

A `COREJ` rule is its own publisher: the organisation is `COREJ`, the rule list is the `COREJ`
one, and the published identifier is the rule's own id.

```yaml
Standards:
- Organization: "COREJ"
  Standards:
  - Name: "SENDIG"
    Version: "3.1.1"
    References:
    - Origin: "COREJ Conformance Rules"
      Rule_Identifier:
        Id: "COREJ-SEND-0001"
        Version: "1"
      Version: "1.0"
```

The three `Version` fields keep their meanings: `3.1.1` is the standard, `1` the rule, and `1.0`
the version of the `COREJ` rule list. Each (Name, Version) puts the rule into a
`rules-corej-<standard>-<version>` package — SDTMIG 3.1.2 / 3.1.3 / 3.2 / 3.3 / 3.4, ADaMIG 1.0 / 1.1 / 1.2 / 1.3,
SENDIG 3.0 / 3.1 / 3.1.1, SENDIG-DART 1.1 / 1.2, SENDIG-GENETOX 1.0, CDASHIG 1.1.1 / 2.0 / 2.1 / 2.2 / 2.3 and
SDTMIG-MD 1.0 / 1.1 today (22 packages). Those packages sit beside the CDISC, FDA and
PMDA packages of the same standard and version, and a user selects one family or the other: the
overlap is deliberate. CDASHIG has no publisher package; its `COREJ` rules check collected data in
CDASH shape, not SDTM submission data. SDTMIG-MD has no publisher package either.

Every `COREJ` rule is **grounded**: each version it lists has its own citation, naming the
document, section and passage the requirement comes from, and a rule stricter than the guide
does not belong in the family. One small class is the exception to the citation: a
**data-integrity assertion** checks a consistency the guide's structures imply but no single
sentence states (an end date that is not before its start date, a source pointer that agrees with
the record it points to). Its citation's `Document` reads `none — data-integrity assertion`, and
it reports at `WARNING`, never `ERROR`. The grounding document is usually the implementation guide itself,
but it may be a **related CDISC document of the same standard family**:

| the rule's subject is defined in | the rule binds | its citation's `Document` names |
|---|---|---|
| the implementation guide | that guide (`SDTMIG`, `ADaMIG`, `SENDIG`, `CDASHIG`) | the guide, e.g. `SDTMIG v3.4` |
| an ADaM sub-document — OCCDS, medical devices, non-compartmental analysis, population PK, time-to-event | **`ADaMIG`**, at the versions the sub-document supports | the sub-document, e.g. `ADaMIG-OCCDS v1.1`, `ADaMIG-NCA v1.0` |
| the SDTM implementation guide for associated persons | **`SDTMIG`** | `SDTMIG-AP v1.0` |
| the SDTM implementation guide for medical devices | **`SDTMIG-MD`**, a standard of its own | `SDTMIG-MD v1.1` |
| the SDTM model rather than its implementation guide | the guide | the model, e.g. `SDTM v2.0` |

So a sub-document rule ships in the implementation guide's package, and a reviewer finds where
it comes from in its [citation](provenance.md#the-docs-file--citations), not in `Standards`.
There is no separate sub-document package: a user validating an OCCDS or medical-device dataset
under ADaMIG 1.3 selects the ADaMIG 1.3 package and receives those rules with it. SDTMIG-MD is the
exception: it has packages of its own, and a run selects an SDTMIG-MD package on its own — the engine
refuses a run that selects it beside an SDTMIG package, naming the separate runs.

## A note on the shipped form

The authored key is `Standards:`. In the generated packages the same tree appears under
`Authorities`, and the `Citations` arrays that live in the [docs sidecar](provenance.md) are
folded back into their `References`.

You never write that form — but if you are reading a shipped package and looking for the block you
authored, that is where it went.

---

**Next:** [Packages and export](packages.md) — what a package is, creating one in the rule
editor, and exporting it — or back to [Anatomy of a rule](../getting-started/anatomy-of-a-rule.md),
or on to [Scenarios](../testing/scenarios.md) to prove the rule works.
