# Language results

Text rules only, typed text, scored on the 30 sentences in [06-language-test-set.md](../06-language-test-set.md) on 17 December 2026.

| Measure | Result | Target |
| --- | --- | --- |
| Medical missed | 0 | 0 |
| Rescue missed | 0 | 0 |
| Needs exactly right | 30 of 30 | 24 or better |
| Numbers right | 30 of 30 | 24 or better |
| Flags exactly right | 30 of 30 | none set |

**These scores overstate how well the rules work.** The rules were written with these 30 sentences in view. A fair score needs the 10 new sentences that the rule writer has not seen, and none have been scored yet. Voice and AI have not been scored either.

The rules add a need when unsure, because a person can remove a wrong chip, but a missed Medical or Rescue may cost a life. They do not read a place out of the sentence; the person enters it in its own field.

To score again, run `./gradlew :core:test` and read `core/build/language.md`.
