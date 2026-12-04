# Packages and export

<!-- Grounded (PLAN-feature-rule-editor-packaging, read off the code, 2026-12-03):
     · what a package is: cumba-corej-authoring PackageAssembler (class javadoc: Triple, discovery
       from Standards, parked rules dropped, a Standards entry naming no package refused),
       PackageAssembler.Triple.fileName / packageFileName; RuleFamily.RELEASED / UNRELEASED.
     · the library standards: rules-src/package-standards.json (_about), PackageStandardsMap.
     · the editor side: rule-editor-rest PackageController (GET /api/packages,
       PUT /api/packages/standards with create, POST /api/packages/export), TemplateController
       prefill (standard= / version=), PathPolicy.TRACKED_FILES; rule-editor-web PackagesPanel,
       NewPackageDialog, AddRulesDialog, ExportDialog, EditorShell.addRulesToPackage.
     · the export's shape and checks: authoring PackageExporter.export (release filter, the
       Problem codes), PackageManifestBuilder (the nullable corpus component), rest ExportExecutor
       (the engine load, the zip: packages, packages.json, LICENSE; no source/, no corpus key).
     · the same code in the build: RuleCorpusGenerator / RuleStorageAssembler delegate to the
       authoring classes; RuleSourceBundleWriter (source/) stays in this repo's test scope. -->

A rule is authored as one file, but it is never shipped as one. It ships inside **packages** —
`rules-<family>-<standard>-<version>.json`, listed by a `packages.json` manifest, with the corpus's
`LICENSE` beside them. This page says what decides a package, how to make a new one in the rule
editor, and how to export packages from the editor to try them before anything is committed.

## What a package is

A package is **not a folder**. It is three coordinates, all taken from the rules themselves:

| coordinate | comes from |
|---|---|
| **family** | the rule's `Core.Id` — `CDISC-…`, `COREJ-…`, `FDA-…`, `PMDA-…`, `DRAFT-…` (the folder under `rules-src/checks/` is the same name) |
| **standard** | a `Name` in the rule's [`Standards`](standards.md) block |
| **version** | the `Version` beside that `Name` |

Every rule is a member of **every** package its `Standards` block names: a CDISC rule listing
SDTMIG 3.2, 3.3 and 3.4 sits in `rules-cdisc-sdtmig-3-2.json`, `…-3-3.json` and `…-3-4.json`.
A package exists exactly when at least one rule of the family names it — there is no list of
packages to keep in step, and no empty package.

Two rules of the assembly follow from this:

- **A parked rule is in no package.** A rule declaring `Executability: "Not Executable"` is
  dropped before the packages are worked out, so it reaches none of them
  ([Executability](identity.md#executability--how-completely-the-rule-evaluates-its-requirement)).
- **A `Standards` entry that names no package is refused**, not skipped — a `Name` without a
  `Version`, or the reverse. Skipping it would quietly take the rule out of a package its author
  meant it to be in.

**Which families ship.** `CDISC`, `COREJ`, `FDA` and `PMDA` are released; `DRAFT` is not — its
packages are built and tested but left out of a release. A family is a release decision, so a
new family is a corpus change made by hand (it has to join the family rosters), never something
the editor creates.

### The library standards of a package — `package-standards.json`

A package also declares which CDISC Library standards a run of it binds: SDTMIG 3.4 rules run
against the `sdtmig/3-4` product, ADaMIG rules against their ADaMIG product **and** a companion
SDTMIG. That is data, in `rules-src/package-standards.json`, keyed **per standard**:

```json
"SDTMIG": {
  "primary": ["sdtmig/{version}"]
},
"ADaMIG": {
  "primary": ["adam/adamig-{version}"],
  "companionByVersion": { "1-3": ["sdtmig/3-4"] }
}
```

`{version}` expands to the package version in dash form (`3.1.2` → `3-1-2`), and the products
are always in the slash form (`sendig/dart-1-1`). Because the entry is per standard, one entry
serves **every** family's and every version's packages of that standard: changing the SDTMIG
entry changes what the CDISC, COREJ, FDA and PMDA SDTMIG packages all declare. A standard with
no entry declares nothing.

## Creating a package in the editor

The editor's **Packages** tab, beside *Rules*, lists the packages of the branch you are on —
committed and uncommitted changes alike — grouped by family, each with its rule count, its
declared library standards and markers for *not released* (DRAFT) and *uncommitted*.

**New package** (edit mode) is a wizard:

1. **Family** — one of the existing families.
2. **Standard** and **version** — the `Name` and `Version` its rules will carry. A standard the
   file already has an entry for is offered, and its entry is shown; a package that exists
   already is named, with a link to add rules to it instead.
3. **Primary library products** and the version's **companion products** — the
   `package-standards.json` entry. *Review the affected packages* then lists every package of
   that standard with what it declares now and after saving, because the entry is shared.
4. **Save and create** writes the entry. Nothing else is written: the file is saved in its own
   format (its notes and key order kept) and is uncommitted, like a saved rule, until you commit
   it **with the package's rules**.

The package does not appear in the list yet — a package is the rules that name it. The wizard's
last step offers the two ways to give it rules:

- **New rule in this package** opens the New rule dialog with the template's first `Standards`
  entry already naming the package (`Name` and `Version`; for a TIG leg package `TIG-SDTM`, the
  `TIG` binding with the leg in `Substandard`). The rest is the usual
  [new rule](../getting-started/your-first-rule.md#starting-from-the-rule-editor).
- **Add existing rules…** picks rules of the family; each opens with the package's `Standards`
  entry added, **unsaved** — `Name` and `Version` only, so give it its `References` — and you
  save each rule as usual. A rule that names the package already is left alone; a rule whose `Standards` block the
  editor cannot extend opens unchanged, to add the entry by hand.

Both are also on each package's menu in the list, so rules can be added to any package later.

> ⚠ `package-standards.json` is edited **only** through the wizard's form, never as text: the
> editor's file view refuses it. A malformed file would break every run of the branch, so the
> form refuses an entry the packaging could not load.

## Exporting packages

**Export…** (in every mode, read-only and anonymous included — it reads, it writes nothing)
assembles the chosen packages from your branch, **uncommitted changes included**, and hands back
a zip:

```
rules-<branch>-<head>.zip
├── packages.json          naming exactly the exported packages
├── rules-cdisc-sdtmig-3-4.json
├── …
└── LICENSE
```

That is the **release shape** — the same package files, manifest and licence a release ships —
with two differences, both deliberate:

- **No `source/` bundle.** The corpus release carries the authored YAML of every shipped rule
  under `source/` (the OSS corpus release does not); the export never does.
- **No `corpus` key in `packages.json`.** That key records which corpus build produced the
  packages; a trial export of a working tree has no such build to record, so the manifest says
  nothing rather than something untrue.

**The DRAFT switch.** By default the export leaves the not-released families out, as a release
does (a selected DRAFT package is named as *left out*). Switch on *Include DRAFT packages* to get
every selected package.

**The validation report.** The export checks what the corpus build checks, and then loads the
packages into the engine:

- the assembly's refusals — an incomplete `Standards` entry, a rule the assembly cannot place, an
  unknown family or package, two packages that would share one file name, an unreadable rule;
- the editor's own **file conventions**, stricter than the build (which keys a rule by its id
  alone): a rule filed under another family's folder than its id's, a file named for another id,
  or two files naming one id — a misfiled rule is refused, never silently dropped;
- an **engine load** of every produced package through its manifest: a package the engine
  refuses to load is a refusal too.

Any refusal means **no zip**: the dialog lists each problem with its code, the rule and the file
it concerns. A valid export comes with a summary beside the download — packages and rules
exported, the DRAFT packages left out, the parked rules that name a selected package (they are in
none), and rules that load with an error of their own (they ship, and report the error when run).

> **The check covers the selection only.** A valid export of two packages does not say the
> whole corpus builds: a broken rule in a package you did not select still fails the corpus gate.

## The editor and the build run the same code

The packages are worked out, assembled, written and checked by one implementation, in the
authoring library (`PackageAssembler`, `PackageExporter`, `PackageManifestBuilder`). The corpus
build is a thin driver over it that reads `rules-src/` from disk; the editor is another driver
that reads your branch. So the editor's package list and export are what the build would produce
from the same rules — they cannot disagree about which rules a package holds, what it declares,
or whether it is valid (the editor only adds its file conventions above). Only the `source/` bundle and the `corpus` key, where a release carries
them, are the build's alone.

---

**Next:** back to [Standards and release](standards.md), or on to
[Running a rule](../getting-started/running-a-rule.md) for how the build turns these packages
into what the engine loads.
