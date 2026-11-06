# Sheet rows a run does not check

<!-- Generated from the corpus's sheet-coverage register; do not edit by hand. -->

The rules in this corpus implement the published rule sheets: the CDISC SDTM and SDTMIG, SEND and ADaM Conformance Rules, the FDA Validator Rules and the PMDA Validation Rules. Each row of a sheet marks the standard versions it applies to. A row is **checked** for a version when a rule that runs for that version cites the row in its `Standards` block (see [Standards and release](../authoring/standards.md)). A rule that is [parked](../glossary.md) runs for no version, so it checks nothing.

This page lists every row and version that no rule checks, and why. It is generated, and it changes with the corpus.

| | rows | row versions |
|---|---:|---:|
| Checked under another rule | 26 | 50 |
| Not checkable from the data | 129 | 418 |
| Version legs not checked | 12 | 16 |
| Not yet implemented | 101 | 393 |

## Checked under another rule

The row states the same check as another row, and the rule of that other row checks it for every version listed. Reports carry the other rule's id.

| Rule sheet | Row | Versions | Checked by |
|---|---|---|---|
| CDISC SDTM and SDTMIG Conformance Rules | CG0091 | SDTMIG 3.4 | same meaning checked by CDISC-CG0661 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0106 | SDTMIG 3.2, 3.3, 3.4 | same meaning checked by CDISC-CG0423 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0110 | SDTMIG 3.2, 3.3, 3.4 | same meaning checked by CDISC-CG0111 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0117 | SDTMIG 3.2 | same meaning checked by CDISC-CG0118 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0120 | SDTMIG 3.2 | same meaning checked by CDISC-CG0121 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0124 | SDTMIG 3.2 | same meaning checked by CDISC-CG0125 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0157 | SDTMIG 3.2, 3.3, 3.4 | same meaning checked by CDISC-CG0367 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0158 | SDTMIG 3.2, 3.3, 3.4 | same meaning checked by CDISC-CG0367 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0254 | SDTMIG 3.2, 3.3, 3.4 | same meaning checked by CDISC-CG0256 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0361 | SDTMIG 3.2, 3.3, 3.4 | same meaning checked by CDISC-CG0362 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0365 | SDTMIG 3.2, 3.3, 3.4 | same meaning checked by CDISC-CG0366 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0433 | SDTMIG 3.2, 3.3 | same meaning checked by CDISC-CG0434 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0552 | SDTMIG 3.4 | same meaning checked by CDISC-CG0626 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0622 | SDTMIG 3.4 | same meaning checked by CDISC-CG0507 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0630 | SDTMIG 3.4 | same meaning checked by CDISC-CG0509 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0635 | SDTMIG 3.4 | same meaning checked by CDISC-CG0510 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0636 | SDTMIG 3.4 | same meaning checked by CDISC-CG0511 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0640 | SDTMIG 3.4 | same meaning checked by CDISC-CG0355 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0642 | SDTMIG 3.4 | same meaning checked by CDISC-CG0356 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0643 | SDTMIG 3.4 | same meaning checked by CDISC-CG0357 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0644 | SDTMIG 3.4 | same meaning checked by CDISC-CG0358 |
| CDISC SEND Conformance Rules | SEND268 | SENDIG 3.0 | same meaning checked by CDISC-SEND-0270 |
| CDISC SEND Conformance Rules | SEND268.1 | SENDIG 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 | same meaning checked by CDISC-SEND-0270 |
| CDISC SEND Conformance Rules | SEND364 | SENDIG-DART 1.1, 1.2 | same meaning checked by CDISC-SEND-0368 |
| FDA Validator Rules | SD0063 | SDTMIG 3.1.2, 3.1.3, 3.2 | same meaning checked by FDA-SD0063A |
| PMDA Validation Rules (SDTM) | SD0063 | SDTMIG 3.1.2, 3.1.3, 3.2 | same meaning checked by PMDA-SD0063A |

## Not checkable from the data

The row cannot be decided from the submitted datasets, states no check, or needs an operation the rule engine does not have yet.

| Rule sheet | Row | Versions | Kind | Why |
|---|---|---|---|---|
| CDISC SDTM and SDTMIG Conformance Rules | CG0020 | SDTMIG 3.2, 3.3, 3.4 | not a check | An exemption to CT membership (MULTIPLE allowed where appropriate) |
| CDISC SDTM and SDTMIG Conformance Rules | CG0021 | SDTMIG 3.2, 3.3, 3.4 | not a check | Permission on extensible codelists (OTHER allowed) |
| CDISC SDTM and SDTMIG Conformance Rules | CG0047 | SDTMIG 3.2, 3.3, 3.4 | not decidable from the data | Whether the verbatim was altered before coding is not recorded |
| CDISC SDTM and SDTMIG Conformance Rules | CG0099 | SDTMIG 3.2, 3.3, 3.4 | not decidable from the data | As CG0047 for --TRT: a pre-coding alteration of the collected name is not recorded |
| CDISC SDTM and SDTMIG Conformance Rules | CG0103 | SDTMIG 3.2, 3.3, 3.4 | not decidable from the data | The protocol's dose unit is not in the data |
| CDISC SDTM and SDTMIG Conformance Rules | CG0104 | SDTMIG 3.2, 3.3, 3.4 | not decidable from the data | The protocol's treatment list is not in the data |
| CDISC SDTM and SDTMIG Conformance Rules | CG0156 | SDTMIG 3.2, 3.3, 3.4 | not decidable from the data | Whether an APID names a pool rather than one person is not recorded |
| CDISC SDTM and SDTMIG Conformance Rules | CG0159 | SDTMIG 3.2, 3.3, 3.4 | not decidable from the data | Whether the relationship is to the study rather than to a subject is not recorded |
| CDISC SDTM and SDTMIG Conformance Rules | CG0160 | SDTMIG 3.2, 3.3, 3.4 | not decidable from the data | The meaning of the SREL text (to whom it relates) is not decidable |
| CDISC SDTM and SDTMIG Conformance Rules | CG0161 | SDTMIG 3.2, 3.3, 3.4 | not decidable from the data | As CG0160 (device context) |
| CDISC SDTM and SDTMIG Conformance Rules | CG0162 | SDTMIG 3.2, 3.3, 3.4 | not decidable from the data | As CG0160 (study context) |
| CDISC SDTM and SDTMIG Conformance Rules | CG0167 | SDTMIG 3.2, 3.3, 3.4 | not decidable from the data | Whether a comment was solicited is not recorded |
| CDISC SDTM and SDTMIG Conformance Rules | CG0186 | SDTMIG 3.2, 3.3, 3.4 | not decidable from the data | the limit-populated / unit-empty proxy (LBORNRLO / LBORRESU) fires on conforming unitless tests (pH, specific gravity, INR) |
| CDISC SDTM and SDTMIG Conformance Rules | CG0187 | SDTMIG 3.2, 3.3, 3.4 | not decidable from the data | the limit-populated / unit-empty proxy (LBORNRHI / LBORRESU) fires on conforming unitless tests (pH, specific gravity, INR) |
| CDISC SDTM and SDTMIG Conformance Rules | CG0188 | SDTMIG 3.2, 3.3, 3.4 | not decidable from the data | the limit-populated / unit-empty proxy (LBSTNRLO / LBSTRESU) fires on conforming unitless tests (pH, specific gravity, INR) |
| CDISC SDTM and SDTMIG Conformance Rules | CG0189 | SDTMIG 3.2, 3.3, 3.4 | not decidable from the data | the limit-populated / unit-empty proxy (LBSTNRHI / LBSTRESU) fires on conforming unitless tests (pH, specific gravity, INR) |
| CDISC SDTM and SDTMIG Conformance Rules | CG0190 | SDTMIG 3.2, 3.3, 3.4 | not decidable from the data | LBSTNRC is a character range; no decidable unit check exists |
| CDISC SDTM and SDTMIG Conformance Rules | CG0192 | SDTMIG 3.2 | not decidable from the data | Which MB records report organisms present is not flagged |
| CDISC SDTM and SDTMIG Conformance Rules | CG0198 | SDTMIG 3.2, 3.3, 3.4 | not decidable from the data | Whether a RELREC relationship was collected (CRF reference / design) or sponsor-derived is not recorded |
| CDISC SDTM and SDTMIG Conformance Rules | CG0236 | SDTMIG 3.2, 3.3, 3.4 | not decidable from the data | What instant --DTC records (collection vs recording) is not recorded |
| CDISC SDTM and SDTMIG Conformance Rules | CG0237 | SDTMIG 3.2, 3.3, 3.4 | not decidable from the data | As CG0236 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0252 | SDTMIG 3.2, 3.3, 3.4 | not decidable from the data | Whether the design allows a non-sequential transition is design knowledge |
| CDISC SDTM and SDTMIG Conformance Rules | CG0298 | SDTMIG 3.2, 3.3, 3.4 | not decidable from the data | Whether a visit is the protocol's is not in the data |
| CDISC SDTM and SDTMIG Conformance Rules | CG0312 | SDTMIG 3.2, 3.3, 3.4 | engine cannot express it yet | Would report conforming non-standard datasets (device, PGx, later-IG domains) unless the dataset's Define-XML standard reference is readable; no accessor reads it |
| CDISC SDTM and SDTMIG Conformance Rules | CG0431 | SDTMIG 3.2, 3.3, 3.4 | not decidable from the data | Whether the item was collected is not recorded |
| CDISC SDTM and SDTMIG Conformance Rules | CG0525 | SDTMIG 3.3, 3.4 | not decidable from the data | whether the sponsor mapped the Other-specify text is its choice |
| CDISC SDTM and SDTMIG Conformance Rules | CG0526 | SDTMIG 3.3, 3.4 | not decidable from the data | Whether the subject declined or did not know their race is not recorded |
| CDISC SDTM and SDTMIG Conformance Rules | CG0548 | SDTMIG 3.3, 3.4 | not decidable from the data | --ORREF shares the single --ORRESU column, so no decidable unit check exists |
| CDISC SDTM and SDTMIG Conformance Rules | CG0551 | SDTMIG 3.3, 3.4 | not decidable from the data | As CG0548 for --STREFN / --STRESU |
| CDISC SDTM and SDTMIG Conformance Rules | CG0563 | SDTMIG 3.3, 3.4 | not decidable from the data | Where a record was derived (collection tool vs sponsor) is not recorded |
| CDISC SDTM and SDTMIG Conformance Rules | CG0568 | SDTMIG 3.3 | not a check | SDTMIG 3.3 discourages --METHOD in Interventions but does not prohibit it; the prohibition is 3.4's, checked by CDISC-CG0621 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0604 | SDTMIG 3.4 | not decidable from the data | Without a parent record, whether the Other-specify name was coded is not recorded in the FA record |
| CDISC SDTM and SDTMIG Conformance Rules | CG0605 | SDTMIG 3.4 | not decidable from the data | As CG0604 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0607 | SDTMIG 3.4 | not decidable from the data | Targeted vs non-targeted test is not a data field |
| CDISC SDTM and SDTMIG Conformance Rules | CG0608 | SDTMIG 3.4 | not decidable from the data | Targeting is not a data field |
| CDISC SDTM and SDTMIG Conformance Rules | CG0609 | SDTMIG 3.4 | not decidable from the data | Non-targeted identification is not a data field (the MCORGIDN code/name pairing is the paired-codelist rows') |
| CDISC SDTM and SDTMIG Conformance Rules | CG0610 | SDTMIG 3.4 | not decidable from the data | Whether a test is a culture characteristic and whether MBTEST names the characterised organism is not decidable (extensible organism codelist) |
| CDISC SDTM and SDTMIG Conformance Rules | CG0614 | SDTMIG 3.4 | not decidable from the data | As CG0607 (sheet duplicate, same text and section) |
| CDISC SDTM and SDTMIG Conformance Rules | CG0615 | SDTMIG 3.4 | not decidable from the data | As CG0608 (sheet duplicate, same text and section) |
| CDISC SDTM and SDTMIG Conformance Rules | CG0616 | SDTMIG 3.4 | not decidable from the data | As CG0609 (sheet duplicate, same text and section) |
| CDISC SDTM and SDTMIG Conformance Rules | CG0617 | SDTMIG 3.4 | not decidable from the data | As CG0610 (sheet duplicate, same text and section) |
| CDISC SEND Conformance Rules | SEND11 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 | engine cannot express it yet | Engine gap: no per-row Library accessor for the variable list (with core) of the dataset an RDOMAIN value names |
| CDISC SEND Conformance Rules | SEND38 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 | not decidable from the data | One submission carries one study's DM |
| CDISC SEND Conformance Rules | SEND53 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 | not decidable from the data | The row is a requirement, not an umbrella, but whether a value is an arbitrary code at collection is not in the data |
| CDISC SEND Conformance Rules | SEND77 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 | not decidable from the data | An alternate-day QNAM cannot be told from any other sponsor QNAM |
| CDISC SEND Conformance Rules | SEND89 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 | not decidable from the data | Whether a value was collected as a code is not in the data |
| CDISC SEND Conformance Rules | SEND90 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 | not decidable from the data | Whether a codelist's codes are statistically meaningful scores is sponsor knowledge, not data |
| CDISC SEND Conformance Rules | SEND93 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 | not decidable from the data | The precision at collection is not recorded anywhere in the data |
| CDISC SEND Conformance Rules | SEND94 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 | not decidable from the data | The derivation and the significant figures it supports are not in the data |
| CDISC SEND Conformance Rules | SEND115 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 | not decidable from the data | Whether a comment is general is the author's intent |
| CDISC SEND Conformance Rules | SEND117 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 | not decidable from the data | Whether a comment concerns one variable is intent |
| CDISC SEND Conformance Rules | SEND128 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 | not decidable from the data | TE start/end rules are free text |
| CDISC SEND Conformance Rules | SEND133.1 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 | not decidable from the data | A mixed lot is visible only through EXLOT itself |
| CDISC SEND Conformance Rules | SEND135 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 | not decidable from the data | Needs the protocol's treatment list |
| CDISC SEND Conformance Rules | SEND162 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 | not decidable from the data | Which records describe the same mass is exactly what --SPID asserts |
| CDISC SEND Conformance Rules | SEND166 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 | not decidable from the data | DDORRES is Req, so a DD record with no result is the required-value finding |
| CDISC SEND Conformance Rules | SEND184.1 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 | not decidable from the data | The tissue schedule is in the protocol, not the data |
| CDISC SEND Conformance Rules | SEND185 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 | not decidable from the data | Which unscheduled tissues were examined is known only through the records themselves |
| CDISC SEND Conformance Rules | SEND210.1 | SENDIG 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 | not decidable from the data | Whether a macroscopic result is subjective is not in the data (MA results are as a rule assigned by a person) |
| CDISC SEND Conformance Rules | SEND215 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 | not decidable from the data | Whether an element is fixed-length is design knowledge |
| CDISC SEND Conformance Rules | SEND217 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 | not a check | A Trial Design modelling statement: TA/TE hold no planned dates, so they cannot express a gap |
| CDISC SEND Conformance Rules | SEND218 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 | not decidable from the data | TESTRL is free text |
| CDISC SEND Conformance Rules | SEND256 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 | not decidable from the data | The row's condition is not in the data - QORIG / QEVAL cannot tell objective from subjective, and the IG's own examples carry QEVAL on COLLECTED / DERIVED records |
| CDISC SEND Conformance Rules | SEND258 | SENDIG 3.0 | not decidable from the data | Whether a comment relates only to a subject is not in the data |
| CDISC SEND Conformance Rules | SEND258.1 | SENDIG 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 | not decidable from the data | As SEND258 (SENDIG 3.1 / 3.1.1 permit a study comment with USUBJID and POOLID null) |
| CDISC SEND Conformance Rules | SEND259 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 | not decidable from the data | Whether a comment concerns a whole domain rather than records is intent |
| CDISC SEND Conformance Rules | SEND261 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 | not a check | Definitional: POOLDEF lists one set of subjects per POOLID |
| CDISC SEND Conformance Rules | SEND265 | SENDIG 3.0 | not a check | Permission (SDTM identifier variables may be added) |
| CDISC SEND Conformance Rules | SEND265.1 | SENDIG 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 | not a check | Permission |
| CDISC SEND Conformance Rules | SEND266 | SENDIG 3.0 | not a check | Permission (SDTM timing variables may be added) |
| CDISC SEND Conformance Rules | SEND266.1 | SENDIG 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 | not a check | Permission |
| CDISC SEND Conformance Rules | SEND267 | SENDIG 3.0 | not a check | Permission (class qualifiers may be added) |
| CDISC SEND Conformance Rules | SEND267.1 | SENDIG 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 | not a check | Permission |
| CDISC SEND Conformance Rules | SEND287 | SENDIG 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 | not a check | Definitional: a shared RELID is what makes records related |
| CDISC SEND Conformance Rules | SEND301 | SENDIG 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 | not decidable from the data | Needs earlier versions of the dataset |
| CDISC SEND Conformance Rules | SEND302 | SENDIG 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 | not decidable from the data | Needs earlier versions of the dataset |
| CDISC SEND Conformance Rules | SEND315 | SENDIG 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 | not decidable from the data | Whether one control group serves several treatment groups is design knowledge |
| CDISC SEND Conformance Rules | SEND316 | SENDIG 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 | not decidable from the data | A sequential lot change is visible only through EXLOT itself |
| CDISC SEND Conformance Rules | SEND337 | SENDIG-DART 1.1, 1.2 | not decidable from the data | Our metadata store's SENDIG-DART 1.1 / 1.2 hold no CV or RE dataset, so these legs cannot be bound |
| CDISC SEND Conformance Rules | SEND369 | SENDIG-DART 1.1, 1.2 | not decidable from the data | Whether a count is a total is not flagged in the data beyond PYRESLOC itself |
| CDISC SEND Conformance Rules | SEND374 | SENDIG-DART 1.1, 1.2 | not decidable from the data | The scheduled fetal examination locations are protocol, not data |
| CDISC SEND Conformance Rules | SEND379 | SENDIG-DART 1.1, 1.2 | not decidable from the data | Whether a repro stage is fixed-length is design knowledge |
| CDISC SEND Conformance Rules | SEND383 | SENDIG-DART 1.1, 1.2 | not a check | Trial Design modelling statement: TT holds no dates |
| CDISC SEND Conformance Rules | SEND384 | SENDIG-DART 1.1, 1.2 | not decidable from the data | TTSTRL is free text |
| CDISC SEND Conformance Rules | SEND396 | SENDIG-DART 1.1, 1.2 | not decidable from the data | Whether a location value is composite (and whether its parts only make sense together) is visible only through its separators |
| CDISC SEND Conformance Rules | SEND404 | SENDIG-DART 1.1, 1.2 | not decidable from the data | The planned event date is protocol, not data |
| CDISC SEND Conformance Rules | SEND405 | SENDIG-DART 1.1, 1.2 | not decidable from the data | The planned event date is protocol, not data |
| CDISC SEND Conformance Rules | SEND406 | SENDIG-DART 1.1, 1.2 | not decidable from the data | The planned event date is protocol, not data |
| CDISC SEND Conformance Rules | SEND414 | SENDIG-DART 1.2 | not decidable from the data | The milestone evaluation schedule is protocol, not data |
| CDISC SEND Conformance Rules | SEND415 | SENDIG-DART 1.2 | not decidable from the data | The milestones evaluated are protocol, not data |
| CDISC SEND Conformance Rules | SEND418 | SENDIG-DART 1.2 | not decidable from the data | Location vs sublocation is a terminology judgement with no CT split available |
| CDISC SEND Conformance Rules | SEND419 | SENDIG-DART 1.2 | not decidable from the data | Detecting sublocation text in FXORRES is a free-text judgement |
| CDISC SEND Conformance Rules | SEND420 | SENDIG-DART 1.2 | not decidable from the data | Location vs sublocation in FXLOC is a terminology judgement with no CT split available |
| CDISC SEND Conformance Rules | SEND421 | SENDIG-DART 1.2 | not decidable from the data | Which sublocations the protocol specified is not in the data |
| CDISC ADaM Conformance Rules | CR41 | ADaMIG 1.0, 1.1, 1.2, 1.3 | not a check | ADaMIG leaves the display format of a numeric date / time / datetime to the producer (1.1-1.3 s3.1.2 note [1]) |
| CDISC ADaM Conformance Rules | CR42 | ADaMIG 1.0, 1.1, 1.2, 1.3 | not a check | ADaMIG leaves the display format of a numeric date / time / datetime to the producer (1.1-1.3 s3.1.2 note [1]) |
| CDISC ADaM Conformance Rules | CR43 | ADaMIG 1.0, 1.1, 1.2, 1.3 | not a check | ADaMIG leaves the display format of a numeric date / time / datetime to the producer (1.1-1.3 s3.1.2 note [1]) |
| CDISC ADaM Conformance Rules | CR86 | ADaMIG 1.0, 1.1, 1.2, 1.3 | not a check | ADaMIG 1.2 / 1.3 s2.3.1 lists what an ADSL-copied variable keeps (values, type, label) - not the format |
| CDISC ADaM Conformance Rules | CR163 | ADaMIG 1.0, 1.1, 1.2, 1.3 | not a check | A definition read as a presence dependency - ADaMIG 1.0-1.3 define BTOXGR as a derivation of ATOXGR of the baseline record |
| CDISC ADaM Conformance Rules | CR166 | ADaMIG 1.0, 1.1, 1.2, 1.3 | not a check | A definition read as a presence dependency - ADaMIG 1.0-1.3 define BNRIND as a derivation of ANRIND of the baseline record |
| CDISC ADaM Conformance Rules | CR167 | ADaMIG 1.0, 1.1, 1.2, 1.3 | not a check | BNRIND is Perm and ABLFL is Cond only on BASE |
| CDISC ADaM Conformance Rules | CR352 | ADaMIG 1.1, 1.2, 1.3 | not a check | AyIND is defined as the relationship of AVAL to AyLO / AyHI (a derivation) |
| CDISC ADaM Conformance Rules | CR583 | ADaMIG 1.2, 1.3 | not a check | A functional dependency the guide relaxes - ADaMIG defines BCHGCATy as a categorization of BCHG, which need not be one-to-one |
| CDISC ADaM Conformance Rules | CR587 | ADaMIG 1.2, 1.3 | not a check | A functional dependency the guide relaxes - ADaMIG defines PBCHGCAy as a categorization of PBCHG, which need not be one-to-one |
| CDISC ADaM Conformance Rules | CR747 | ADaMIG 1.1 | not a check | A functional dependency the guide relaxes - ADaMIG defines AVALCATy as a categorization of AVAL, which need not be one-to-one |
| CDISC ADaM Conformance Rules | CR748 | ADaMIG 1.2, 1.3 | not a check | A functional dependency the guide relaxes - ADaMIG defines AVALCATy as a categorization of AVAL, which need not be one-to-one |
| CDISC ADaM Conformance Rules | CR749 | ADaMIG 1.1, 1.2, 1.3 | not a check | A functional dependency the guide relaxes - ADaMIG defines BASECATy as a categorization of BASE, which need not be one-to-one |
| CDISC ADaM Conformance Rules | CR750 | ADaMIG 1.1, 1.2, 1.3 | not a check | A functional dependency the guide relaxes - ADaMIG defines CHGCATy as a categorization of CHG, which need not be one-to-one |
| CDISC ADaM Conformance Rules | CR751 | ADaMIG 1.1, 1.2, 1.3 | not a check | A functional dependency the guide relaxes - ADaMIG defines PCHGCATy as a categorization of PCHG, which need not be one-to-one |
| PMDA Validation Rules (ADaM) | AD0041 | ADaMIG 1.0, 1.1, 1.2, 1.3 | not a check | ADaMIG leaves the display format of a numeric date / time / datetime to the producer (1.1-1.3 s3.1.2 note [1]) |
| PMDA Validation Rules (ADaM) | AD0042 | ADaMIG 1.0, 1.1, 1.2, 1.3 | not a check | ADaMIG leaves the display format of a numeric date / time / datetime to the producer (1.1-1.3 s3.1.2 note [1]) |
| PMDA Validation Rules (ADaM) | AD0043 | ADaMIG 1.0, 1.1, 1.2, 1.3 | not a check | ADaMIG leaves the display format of a numeric date / time / datetime to the producer (1.1-1.3 s3.1.2 note [1]) |
| PMDA Validation Rules (ADaM) | AD0163 | ADaMIG 1.0, 1.1, 1.2, 1.3 | not a check | A presence dependency ADaMIG 1.0-1.3 do not state - BTOXGR present => ATOXGR present |
| PMDA Validation Rules (ADaM) | AD0164 | ADaMIG 1.0, 1.1, 1.2, 1.3 | not a check | A presence dependency ADaMIG 1.0-1.3 do not state - BTOXGR present => ABLFL present |
| PMDA Validation Rules (ADaM) | AD0166 | ADaMIG 1.0, 1.1, 1.2, 1.3 | not a check | A presence dependency ADaMIG 1.0-1.3 do not state - BNRIND present => ANRIND present |
| PMDA Validation Rules (ADaM) | AD0170 | ADaMIG 1.0, 1.1 | not a check | A presence dependency ADaMIG 1.0-1.3 do not state - STARTDT present => CNSR present |
| PMDA Validation Rules (ADaM) | AD0245 | ADaMIG 1.0, 1.1, 1.2, 1.3 | not a check | A presence dependency ADaMIG 1.0-1.3 do not state - CNSR present => STARTDT present |
| PMDA Validation Rules (ADaM) | AD0246 | ADaMIG 1.0, 1.1, 1.2, 1.3 | not a check | A presence dependency ADaMIG 1.0-1.3 do not state - CNSR present => ADT or ADTM present |
| PMDA Validation Rules (ADaM) | AD0250 | ADaMIG 1.0, 1.1, 1.2, 1.3 | not a check | A presence dependency ADaMIG 1.0-1.3 do not state - EVNTDESC or CNSDTDSC present => CNSR present |
| PMDA Validation Rules (ADaM) | AD0283 | ADaMIG 1.0 | not decidable from the data | ADaMIG 1.0 (the core document) does not define ASEV / ASEVN (0 occurrences) |
| PMDA Validation Rules (ADaM) | AD0284 | ADaMIG 1.0 | not decidable from the data | ADaMIG 1.0 (the core document) does not define ASEV / ASEVN (0 occurrences) |
| PMDA Validation Rules (ADaM) | AD0289 | ADaMIG 1.0 | not decidable from the data | ADaMIG 1.0 (the core document) does not define AREL / ARELN (0 occurrences) |
| PMDA Validation Rules (ADaM) | AD0290 | ADaMIG 1.0 | not decidable from the data | ADaMIG 1.0 (the core document) does not define AREL / ARELN (0 occurrences) |
| PMDA Validation Rules (ADaM) | AD0295 | ADaMIG 1.0 | not decidable from the data | ADaMIG 1.0 (the core document) does not define ATOXGRN (0 occurrences) |
| PMDA Validation Rules (ADaM) | AD0296 | ADaMIG 1.0 | not decidable from the data | ADaMIG 1.0 (the core document) does not define ATOXGRN (0 occurrences) |
| PMDA Validation Rules (ADaM) | AD0352 | ADaMIG 1.1, 1.2, 1.3 | not a check | A presence dependency ADaMIG 1.0-1.3 do not state - AyIND present => one of AyLO / AyHI / AyLOC / AyHIC present |
| PMDA Validation Rules (ADaM) | AD0366B | ADaMIG 1.0, 1.1, 1.2, 1.3 | not a check | ADaMIG defines a population flag by membership of the SAP-defined population |
| PMDA Validation Rules (ADaM) | AD1025 | ADaMIG 1.0, 1.1, 1.2, 1.3 | not a check | The row is a run prerequisite (SDTM AE supplied with the ADaM run), not a statement about the data |
| PMDA Validation Rules (ADaM) | AD1026 | ADaMIG 1.0, 1.1, 1.2, 1.3 | not a check | The row is a run prerequisite (SDTM EX supplied with the ADaM run), not a statement about the data |

## Version legs not checked

The row is checked, but not for these versions; each row says why.

| Rule sheet | Row | Versions | Why |
|---|---|---|---|
| CDISC SDTM and SDTMIG Conformance Rules | CG0467 | SDTMIG 3.2, 3.3 | SDTMIG 3.2 and 3.3 restrict --STDTC in Findings only for collection over an interval; the unconditional restriction the row states first appears in SDTMIG 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0552 | SDTMIG 3.3 | SDTMIG 3.3 places no restriction on --RESLOC; it joins the variables never to be used only in SDTMIG 3.4 |
| CDISC ADaM Conformance Rules | CR85 | ADaMIG 1.0, 1.1 | ADaMIG 1.0 and 1.1 state no label equality with ADSL |
| CDISC ADaM Conformance Rules | CR320 | ADaMIG 1.0 | ADaMIG 1.0 states no dataset label requirement |
| CDISC ADaM Conformance Rules | CR321 | ADaMIG 1.0, 1.1 | ADaMIG 1.0 states no dataset label, and 1.1 only the direction from ADSL to its label, never the converse |
| PMDA Validation Rules (ADaM) | AD0123 | ADaMIG 1.2, 1.3 | version narrowing ruled by the owner |
| PMDA Validation Rules (ADaM) | AD0251 | ADaMIG 1.0 | version narrowing ruled by the owner |
| PMDA Validation Rules (ADaM) | AD0269 | ADaMIG 1.0 | version narrowing ruled by the owner |
| PMDA Validation Rules (ADaM) | AD0272 | ADaMIG 1.0 | version narrowing ruled by the owner |
| PMDA Validation Rules (ADaM) | AD0295B | ADaMIG 1.1 | version narrowing ruled by the owner |
| PMDA Validation Rules (ADaM) | AD0296B | ADaMIG 1.1 | version narrowing ruled by the owner |
| PMDA Validation Rules (ADaM) | AD0320 | ADaMIG 1.0 | version narrowing ruled by the owner |

## Not yet implemented

Rows and versions a rule is still to be written for.

| Rule sheet | Row | Versions |
|---|---|---|
| CDISC SDTM and SDTMIG Conformance Rules | CG0002 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0015 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0076 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0097 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0098 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0173 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0196 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0238 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0249 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0251 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0253 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0295 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0296 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0375 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0399 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0466 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0527 | SDTMIG 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0555 | SDTMIG 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0556 | SDTMIG 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0557 | SDTMIG 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0558 | SDTMIG 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0559 | SDTMIG 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0560 | SDTMIG 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0651 | SDTMIG 3.3, 3.4 |
| CDISC SEND Conformance Rules | SEND42 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND65 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND69 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND71.1 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND88 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND92 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND96 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND98 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND99 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND121 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND136 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND157 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND158 | SENDIG 3.0 |
| CDISC SEND Conformance Rules | SEND158.1 | SENDIG 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND159.1 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND160 | SENDIG 3.0 |
| CDISC SEND Conformance Rules | SEND160.1 | SENDIG 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND170 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND171 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND176 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND179 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND181 | SENDIG 3.0 |
| CDISC SEND Conformance Rules | SEND187 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND189 | SENDIG 3.0 |
| CDISC SEND Conformance Rules | SEND189.1 | SENDIG 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND190 | SENDIG 3.0 |
| CDISC SEND Conformance Rules | SEND190.1 | SENDIG 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND193 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND197 | SENDIG 3.0 |
| CDISC SEND Conformance Rules | SEND209 | SENDIG 3.0 |
| CDISC SEND Conformance Rules | SEND210 | SENDIG 3.0 |
| CDISC SEND Conformance Rules | SEND219 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND227 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND228 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND229 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND239 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND242 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND247.1 | SENDIG 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND260 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND284 | SENDIG 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND285 | SENDIG 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND313 | SENDIG 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND320 | SENDIG 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND321 | SENDIG 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND322 | SENDIG 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND325 | SENDIG 3.1.1; SENDIG-DART 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND332 | SENDIG 3.1.1; SENDIG-DART 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND334 | SENDIG 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND335 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND337 | SENDIG 3.1, 3.1.1; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND347 | SENDIG 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND356 | SENDIG-DART 1.1, 1.2 |
| CDISC SEND Conformance Rules | SEND362 | SENDIG-DART 1.1, 1.2 |
| CDISC SEND Conformance Rules | SEND385 | SENDIG-DART 1.1, 1.2 |
| CDISC SEND Conformance Rules | SEND394 | SENDIG-DART 1.1, 1.2 |
| CDISC SEND Conformance Rules | SEND395 | SENDIG-DART 1.1, 1.2 |
| CDISC SEND Conformance Rules | SEND408 | SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND409 | SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND410 | SENDIG-GENETOX 1.0 |
| PMDA Validation Rules (ADaM) | CT2003 | ADaMIG 1.0, 1.1, 1.2, 1.3 |
| PMDA Validation Rules (ADaM) | CT2004 | ADaMIG 1.0, 1.1, 1.2, 1.3 |
| PMDA Validation Rules (ADaM) | CT2005 | ADaMIG 1.0, 1.1, 1.2, 1.3 |
| PMDA Validation Rules (ADaM) | CT2006 | ADaMIG 1.0, 1.1, 1.2, 1.3 |
| PMDA Validation Rules (ADaM) | SD0037 | ADaMIG 1.0, 1.1, 1.2, 1.3 |
| PMDA Validation Rules (ADaM) | SD0054 | ADaMIG 1.0, 1.1, 1.2, 1.3 |
| PMDA Validation Rules (ADaM) | SD0059 | ADaMIG 1.0, 1.1, 1.2, 1.3 |
| PMDA Validation Rules (ADaM) | SD0060 | ADaMIG 1.0, 1.1, 1.2, 1.3 |
| PMDA Validation Rules (ADaM) | SD0061 | ADaMIG 1.0, 1.1, 1.2, 1.3 |
| PMDA Validation Rules (ADaM) | SD1063 | ADaMIG 1.0, 1.1, 1.2, 1.3 |
| PMDA Validation Rules (ADaM) | SD1082 | ADaMIG 1.0, 1.1, 1.2, 1.3 |
| PMDA Validation Rules (ADaM) | SD1142 | ADaMIG 1.0, 1.1, 1.2, 1.3 |
| PMDA Validation Rules (ADaM) | SD1228 | ADaMIG 1.0, 1.1, 1.2, 1.3 |
| PMDA Validation Rules (ADaM) | SD1229 | ADaMIG 1.0, 1.1, 1.2, 1.3 |
| PMDA Validation Rules (ADaM) | SD1230 | ADaMIG 1.0, 1.1, 1.2, 1.3 |
| PMDA Validation Rules (ADaM) | SD1231 | ADaMIG 1.0, 1.1, 1.2, 1.3 |
| PMDA Validation Rules (ADaM) | SD1324 | ADaMIG 1.0, 1.1, 1.2, 1.3 |
| PMDA Validation Rules (ADaM) | SD1325 | ADaMIG 1.0, 1.1, 1.2, 1.3 |

---

**Next:** [The guide index](../index.md)
