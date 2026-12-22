# Offline English word details

`assets/word_details.tsv.gz` excerpts the Chinese translation and English
definition fields of the **regular** ECDICT corpus (not ECDICT-ultimate).
The bundled forward-dictionary asset controls headword inclusion.
This supplementary notice updates the content description in
`assets/ECDICT-LICENSE.txt`: the compact forward asset itself has no English
definitions, but this separate details asset contains some.

- Author: Linwei / skywind3000.
- Project: <https://github.com/skywind3000/ECDICT>
- Source revision: `39cfb9672c0906b63569e0453c2e6abfb9ab182a`.
- Source: <https://raw.githubusercontent.com/skywind3000/ECDICT/39cfb9672c0906b63569e0453c2e6abfb9ab182a/ecdict.csv>
- Source SHA-256: `d1ecbdf9ee2b920afb6f430ca6b6bb9f559588cf0dff86e04bd255f9390843cc`.
- License: MIT; the complete upstream license text and copyright notice are
  in `assets/ECDICT-LICENSE.txt`.
- ECDICT is a multi-source corpus without per-entry provenance. Its maintainer
  discusses offline inclusion and attribution in
  <https://github.com/skywind3000/ECDICT/issues/134>.

Sense lists are shortened, with whitespace and part-of-speech shorthand
normalized. No corpus rankings, tags, or separate examples are packaged in
this asset. The deterministic generator is `tools/build_dictionary_details.py`.
