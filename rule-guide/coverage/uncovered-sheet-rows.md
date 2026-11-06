# Sheet rows a run does not check

<!-- Generated from the corpus's sheet-coverage register; do not edit by hand. -->

The rules in this corpus implement the published rule sheets: the CDISC SDTM and SDTMIG, SEND and ADaM Conformance Rules, the FDA Validator Rules and the PMDA Validation Rules. Each row of a sheet marks the standard versions it applies to. A row is **checked** for a version when a rule that runs for that version cites the row in its `Standards` block (see [Standards and release](../authoring/standards.md)). A rule that is [parked](../glossary.md) runs for no version, so it checks nothing.

This page lists every row and version that no rule checks, and why. It is generated, and it changes with the corpus.

| | rows | row versions |
|---|---:|---:|
| Checked under another rule | 0 | 0 |
| Not checkable from the data | 0 | 0 |
| Version legs not checked | 5 | 8 |
| Not yet implemented | 262 | 869 |

## Checked under another rule

The row states the same check as another row, and the rule of that other row checks it for every version listed. Reports carry the other rule's id.

None.

## Not checkable from the data

The row cannot be decided from the submitted datasets, states no check, or needs an operation the rule engine does not have yet.

None.

## Version legs not checked

The row is checked, but not for these versions; each row says why.

| Rule sheet | Row | Versions | Why |
|---|---|---|---|
| CDISC SDTM and SDTMIG Conformance Rules | CG0467 | SDTMIG 3.2, 3.3 | SDTMIG 3.2 and 3.3 restrict --STDTC in Findings only for collection over an interval; the unconditional restriction the row states first appears in SDTMIG 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0552 | SDTMIG 3.3 | SDTMIG 3.3 places no restriction on --RESLOC; it joins the variables never to be used only in SDTMIG 3.4 |
| CDISC ADaM Conformance Rules | CR85 | ADaMIG 1.0, 1.1 | ADaMIG 1.0 and 1.1 state no label equality with ADSL |
| CDISC ADaM Conformance Rules | CR320 | ADaMIG 1.0 | ADaMIG 1.0 states no dataset label requirement |
| CDISC ADaM Conformance Rules | CR321 | ADaMIG 1.0, 1.1 | ADaMIG 1.0 states no dataset label, and 1.1 only the direction from ADSL to its label, never the converse |

## Not yet implemented

Rows and versions a rule is still to be written for.

| Rule sheet | Row | Versions |
|---|---|---|
| CDISC SDTM and SDTMIG Conformance Rules | CG0002 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0015 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0020 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0021 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0047 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0076 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0091 | SDTMIG 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0097 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0098 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0099 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0103 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0104 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0106 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0110 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0117 | SDTMIG 3.2 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0120 | SDTMIG 3.2 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0124 | SDTMIG 3.2 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0156 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0157 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0158 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0159 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0160 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0161 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0162 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0167 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0173 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0186 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0187 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0188 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0189 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0190 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0192 | SDTMIG 3.2 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0196 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0198 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0236 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0237 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0238 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0249 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0251 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0252 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0253 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0254 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0295 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0296 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0298 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0312 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0361 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0365 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0375 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0399 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0431 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0433 | SDTMIG 3.2, 3.3 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0466 | SDTMIG 3.2, 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0525 | SDTMIG 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0526 | SDTMIG 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0527 | SDTMIG 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0548 | SDTMIG 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0551 | SDTMIG 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0552 | SDTMIG 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0555 | SDTMIG 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0556 | SDTMIG 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0557 | SDTMIG 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0558 | SDTMIG 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0559 | SDTMIG 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0560 | SDTMIG 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0563 | SDTMIG 3.3, 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0568 | SDTMIG 3.3 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0604 | SDTMIG 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0605 | SDTMIG 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0607 | SDTMIG 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0608 | SDTMIG 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0609 | SDTMIG 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0610 | SDTMIG 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0614 | SDTMIG 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0615 | SDTMIG 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0616 | SDTMIG 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0617 | SDTMIG 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0622 | SDTMIG 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0630 | SDTMIG 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0635 | SDTMIG 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0636 | SDTMIG 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0640 | SDTMIG 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0642 | SDTMIG 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0643 | SDTMIG 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0644 | SDTMIG 3.4 |
| CDISC SDTM and SDTMIG Conformance Rules | CG0651 | SDTMIG 3.3, 3.4 |
| CDISC SEND Conformance Rules | SEND11 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND38 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND42 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND53 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND65 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND69 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND71.1 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND77 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND88 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND89 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND90 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND92 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND93 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND94 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND96 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND98 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND99 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND115 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND117 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND121 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND128 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND133.1 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND135 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND136 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND157 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND158 | SENDIG 3.0 |
| CDISC SEND Conformance Rules | SEND158.1 | SENDIG 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND159.1 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND160 | SENDIG 3.0 |
| CDISC SEND Conformance Rules | SEND160.1 | SENDIG 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND162 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND166 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND170 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND171 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND176 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND179 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND181 | SENDIG 3.0 |
| CDISC SEND Conformance Rules | SEND184.1 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND185 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND187 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND189 | SENDIG 3.0 |
| CDISC SEND Conformance Rules | SEND189.1 | SENDIG 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND190 | SENDIG 3.0 |
| CDISC SEND Conformance Rules | SEND190.1 | SENDIG 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND193 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND197 | SENDIG 3.0 |
| CDISC SEND Conformance Rules | SEND209 | SENDIG 3.0 |
| CDISC SEND Conformance Rules | SEND210 | SENDIG 3.0 |
| CDISC SEND Conformance Rules | SEND210.1 | SENDIG 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND215 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND217 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND218 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND219 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND227 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND228 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND229 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND239 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND242 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND247.1 | SENDIG 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND256 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND258 | SENDIG 3.0 |
| CDISC SEND Conformance Rules | SEND258.1 | SENDIG 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND259 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND260 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND261 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND265 | SENDIG 3.0 |
| CDISC SEND Conformance Rules | SEND265.1 | SENDIG 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND266 | SENDIG 3.0 |
| CDISC SEND Conformance Rules | SEND266.1 | SENDIG 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND267 | SENDIG 3.0 |
| CDISC SEND Conformance Rules | SEND267.1 | SENDIG 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND268 | SENDIG 3.0 |
| CDISC SEND Conformance Rules | SEND268.1 | SENDIG 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND284 | SENDIG 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND285 | SENDIG 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND287 | SENDIG 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND301 | SENDIG 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND302 | SENDIG 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND313 | SENDIG 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND315 | SENDIG 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND316 | SENDIG 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND320 | SENDIG 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND321 | SENDIG 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND322 | SENDIG 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND325 | SENDIG 3.1.1; SENDIG-DART 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND332 | SENDIG 3.1.1; SENDIG-DART 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND334 | SENDIG 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND335 | SENDIG 3.0, 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND337 | SENDIG 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND347 | SENDIG 3.1, 3.1.1; SENDIG-DART 1.1, 1.2; SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND356 | SENDIG-DART 1.1, 1.2 |
| CDISC SEND Conformance Rules | SEND362 | SENDIG-DART 1.1, 1.2 |
| CDISC SEND Conformance Rules | SEND364 | SENDIG-DART 1.1, 1.2 |
| CDISC SEND Conformance Rules | SEND369 | SENDIG-DART 1.1, 1.2 |
| CDISC SEND Conformance Rules | SEND374 | SENDIG-DART 1.1, 1.2 |
| CDISC SEND Conformance Rules | SEND379 | SENDIG-DART 1.1, 1.2 |
| CDISC SEND Conformance Rules | SEND383 | SENDIG-DART 1.1, 1.2 |
| CDISC SEND Conformance Rules | SEND384 | SENDIG-DART 1.1, 1.2 |
| CDISC SEND Conformance Rules | SEND385 | SENDIG-DART 1.1, 1.2 |
| CDISC SEND Conformance Rules | SEND394 | SENDIG-DART 1.1, 1.2 |
| CDISC SEND Conformance Rules | SEND395 | SENDIG-DART 1.1, 1.2 |
| CDISC SEND Conformance Rules | SEND396 | SENDIG-DART 1.1, 1.2 |
| CDISC SEND Conformance Rules | SEND404 | SENDIG-DART 1.1, 1.2 |
| CDISC SEND Conformance Rules | SEND405 | SENDIG-DART 1.1, 1.2 |
| CDISC SEND Conformance Rules | SEND406 | SENDIG-DART 1.1, 1.2 |
| CDISC SEND Conformance Rules | SEND408 | SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND409 | SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND410 | SENDIG-GENETOX 1.0 |
| CDISC SEND Conformance Rules | SEND414 | SENDIG-DART 1.2 |
| CDISC SEND Conformance Rules | SEND415 | SENDIG-DART 1.2 |
| CDISC SEND Conformance Rules | SEND418 | SENDIG-DART 1.2 |
| CDISC SEND Conformance Rules | SEND419 | SENDIG-DART 1.2 |
| CDISC SEND Conformance Rules | SEND420 | SENDIG-DART 1.2 |
| CDISC SEND Conformance Rules | SEND421 | SENDIG-DART 1.2 |
| CDISC ADaM Conformance Rules | CR41 | ADaMIG 1.0, 1.1, 1.2, 1.3 |
| CDISC ADaM Conformance Rules | CR42 | ADaMIG 1.0, 1.1, 1.2, 1.3 |
| CDISC ADaM Conformance Rules | CR43 | ADaMIG 1.0, 1.1, 1.2, 1.3 |
| CDISC ADaM Conformance Rules | CR86 | ADaMIG 1.0, 1.1, 1.2, 1.3 |
| CDISC ADaM Conformance Rules | CR163 | ADaMIG 1.0, 1.1, 1.2, 1.3 |
| CDISC ADaM Conformance Rules | CR166 | ADaMIG 1.0, 1.1, 1.2, 1.3 |
| CDISC ADaM Conformance Rules | CR167 | ADaMIG 1.0, 1.1, 1.2, 1.3 |
| CDISC ADaM Conformance Rules | CR352 | ADaMIG 1.1, 1.2, 1.3 |
| CDISC ADaM Conformance Rules | CR583 | ADaMIG 1.2, 1.3 |
| CDISC ADaM Conformance Rules | CR587 | ADaMIG 1.2, 1.3 |
| CDISC ADaM Conformance Rules | CR747 | ADaMIG 1.1 |
| CDISC ADaM Conformance Rules | CR748 | ADaMIG 1.2, 1.3 |
| CDISC ADaM Conformance Rules | CR749 | ADaMIG 1.1, 1.2, 1.3 |
| CDISC ADaM Conformance Rules | CR750 | ADaMIG 1.1, 1.2, 1.3 |
| CDISC ADaM Conformance Rules | CR751 | ADaMIG 1.1, 1.2, 1.3 |
| FDA Validator Rules | SD0063 | SDTMIG 3.1.2, 3.1.3, 3.2 |
| PMDA Validation Rules (SDTM) | SD0063 | SDTMIG 3.1.2, 3.1.3, 3.2 |
| PMDA Validation Rules (ADaM) | AD0041 | ADaMIG 1.0, 1.1, 1.2, 1.3 |
| PMDA Validation Rules (ADaM) | AD0042 | ADaMIG 1.0, 1.1, 1.2, 1.3 |
| PMDA Validation Rules (ADaM) | AD0043 | ADaMIG 1.0, 1.1, 1.2, 1.3 |
| PMDA Validation Rules (ADaM) | AD0123 | ADaMIG 1.2, 1.3 |
| PMDA Validation Rules (ADaM) | AD0163 | ADaMIG 1.0, 1.1, 1.2, 1.3 |
| PMDA Validation Rules (ADaM) | AD0164 | ADaMIG 1.0, 1.1, 1.2, 1.3 |
| PMDA Validation Rules (ADaM) | AD0166 | ADaMIG 1.0, 1.1, 1.2, 1.3 |
| PMDA Validation Rules (ADaM) | AD0170 | ADaMIG 1.0, 1.1 |
| PMDA Validation Rules (ADaM) | AD0245 | ADaMIG 1.0, 1.1, 1.2, 1.3 |
| PMDA Validation Rules (ADaM) | AD0246 | ADaMIG 1.0, 1.1, 1.2, 1.3 |
| PMDA Validation Rules (ADaM) | AD0250 | ADaMIG 1.0, 1.1, 1.2, 1.3 |
| PMDA Validation Rules (ADaM) | AD0251 | ADaMIG 1.0 |
| PMDA Validation Rules (ADaM) | AD0269 | ADaMIG 1.0 |
| PMDA Validation Rules (ADaM) | AD0272 | ADaMIG 1.0 |
| PMDA Validation Rules (ADaM) | AD0283 | ADaMIG 1.0 |
| PMDA Validation Rules (ADaM) | AD0284 | ADaMIG 1.0 |
| PMDA Validation Rules (ADaM) | AD0289 | ADaMIG 1.0 |
| PMDA Validation Rules (ADaM) | AD0290 | ADaMIG 1.0 |
| PMDA Validation Rules (ADaM) | AD0295 | ADaMIG 1.0 |
| PMDA Validation Rules (ADaM) | AD0295B | ADaMIG 1.1 |
| PMDA Validation Rules (ADaM) | AD0296 | ADaMIG 1.0 |
| PMDA Validation Rules (ADaM) | AD0296B | ADaMIG 1.1 |
| PMDA Validation Rules (ADaM) | AD0320 | ADaMIG 1.0 |
| PMDA Validation Rules (ADaM) | AD0352 | ADaMIG 1.1, 1.2, 1.3 |
| PMDA Validation Rules (ADaM) | AD0366B | ADaMIG 1.0, 1.1, 1.2, 1.3 |
| PMDA Validation Rules (ADaM) | AD1025 | ADaMIG 1.0, 1.1, 1.2, 1.3 |
| PMDA Validation Rules (ADaM) | AD1026 | ADaMIG 1.0, 1.1, 1.2, 1.3 |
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
