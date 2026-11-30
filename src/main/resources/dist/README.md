# CDISC rule corpus

The rule packages coreJ executes, as released.

## What is in here

| File | What it is |
|---|---|
| `packages.json` | the manifest: one entry per package, naming its family, standard, version and rule count |
| `rules-<family>-<standard>-<version>.json` | one rule package |

Point a coreJ run at this directory:

```bash
CdiscValidate --rules-dir <this directory> ...
```

The Define-XML conformance corpus ships as a **separate** archive
(`corej-rules-define-<version>.zip`), because a consumer may want one without the other.

⛔ The **DRAFT family is not released.** Those are candidate rules still being worked on —
generated and tested in the repository, deliberately kept out of every release archive, so
no run against this corpus can execute an unpublished draft. One consequence is visible in
`packages.json`: there is **no TIG 1.0 package**, because every TIG rule is still a draft.

## The `COREJ` family — select one family per standard

Beside the publisher families (`CDISC`, `FDA`, `PMDA`) the corpus ships a fourth family, **`COREJ`**:
rules this project writes directly from the implementation guides — one rule per requirement a
guide states, each citing the section it is grounded on, nothing stricter than the guide (the
exception is a small class of data-integrity assertions, such as an end date before its start
date, which no single sentence states and which report as warnings). Their
ids are `COREJ-SDTM-nnnn`, `COREJ-ADAM-nnnn`, `COREJ-SEND-nnnn` and `COREJ-CDASH-nnnn`; they are
not renumbered publisher rules, so a `COREJ` finding carries no CDISC, FDA or PMDA rule id. The
packages are `rules-corej-<standard>-<version>.json`, for SDTMIG 3.1.2, 3.1.3, 3.2, 3.3 and 3.4, ADaMIG 1.0, 1.1,
1.2 and 1.3, SENDIG 3.0, 3.1 and 3.1.1, SENDIG-DART 1.1 and 1.2, SENDIG-GENETOX 1.0, CDASHIG
1.1.1, 2.0, 2.1, 2.2 and 2.3, and SDTMIG-MD 1.0 and 1.1 (22 packages). An SDTMIG-MD package (medical
devices) runs on its own: a run that selects it beside an SDTMIG package is refused, with a message naming
the separate runs. The CDASHIG packages check
**collected data in CDASH shape** (for example an EDC export), not SDTM submission data: select one
for data that follows CDASHIG, never for an SDTM submission. A CDASHIG run reads the CDASHIG metadata of its version (field order, data types, the CDASH core and the codelist of each field) and binds its CDASH and its SDTM controlled terminology together, so the CDASHIG rules that check a field against its codelist need both CT packages in the run. The CDASHIG date rules read a collected date in the house convention `DD-MON-YYYY` (an English month abbreviation, an unknown part written `UN` / `UNK` for the day or month and `UNK` / `UNKN` for the year, set per run with `--date-unknown-token`). A run may declare the study's own convention as well — local-language month names (`--date-month-names`, twelve per table, January first) and further layouts (`--date-layout`, e.g. `DD.MM.YYYY`), or `collectedDates` in a REST run request, or the data browser's coreJ check fields **Collected Date Month Names** and **Collected Date Layouts** — and those are read beside the house convention; a date written in a convention neither reads is not read, and is reported only where a run that declares layouts finds an all-numeric date they read as no date or as two (`COREJ-CDASH-6175`). The rules that need the declaration (`COREJ-CDASH-0228`, `COREJ-CDASH-6175`) are skipped on a run that declares none. Rules grounded in a related CDISC document of the same standard family
(an ADaM sub-document such as OCCDS or the ADaM medical-device document, or the SDTMIG for associated
persons) belong to the implementation guide's own package and name that document in their
citation.

⚠ **A `COREJ` package and a publisher package of the same standard and version overlap.** Many
`COREJ` rules check the same requirement as a CDISC, FDA or PMDA rule, and nothing removes the
duplicate: select both and the report carries the same problem twice, once under each rule id.
**Select one family per standard and version** — the `COREJ` package, or the publisher packages.
No publisher family has a CDASHIG package, so the CDASHIG packages overlap with nothing.
The data browser's check offers the `COREJ` packages but never pre-selects one, and its **Rule
Packages** field names the standards and versions that have both.

**Coverage** (re-derived 2026-11-03 from the packaged `rules-corej-*.json` manifests against the
metadata store's dataset lists): every dataset that SDTMIG 3.2 (46 datasets), 3.3 (59) and 3.4 (63)
and SENDIG 3.0 (28), 3.1 and 3.1.1 (30 each) define has domain-specific `COREJ` rules. Some
datasets have only a few; for those, the class and general rules carry the rest. The measure
covers SDTMIG 3.2 / 3.3 / 3.4 and SENDIG only; it is not derived for SDTMIG 3.1.2 / 3.1.3 or the
CDASHIG packages.

## ⚠ Which rules am I actually running?

The archive's version is the *corpus* version — it answers "can this be reproduced", not "which
SDTMIG rules are in it". Those are different questions, and the second is the one that matters
when you are reading a validation report.

**`packages.json` is the answer.** It lists every constituent standard and version — sdtmig 3-4,
adamig 1-3, sendig 3-1-1, define 2-1 and the rest — with the number of rules each contributes.
Read it, and record it beside any result you intend to defend.

## ⚠ Release assets are mutable

Unlike a Maven Central artifact, a release asset can be replaced in place. **The reproducibility
guarantee therefore lives in your pinned copy and its hash, not in the release.** If a run's
result matters, keep the archive you ran and its checksum; do not assume that re-downloading the
same tag returns the same bytes.

## Provenance

Every package here is generated from the authored source in `rules-src/` during the coreJ build —
it is not a committed artifact that can fall behind its source. The authored source carries more
than the released packages do: full citation text, the nested authority tree, and the originating
`Source` block are all kept in the repository and deliberately stripped from the release, which is
what makes this archive ~14 MB rather than ~80 MB. Nothing the validation report prints is
affected; the published rule ids (`CG0176`, `TIG0405`, the FDA ids) are preserved exactly.
