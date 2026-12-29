# Independent V9 baseline

Commit: `69e8258d80b6196ba84282563d29e35a08c4dc76`. Do not compare percentages across suites.

| Evidence | Observed on the V9 source |
|---|---|
| TypeScript and named tests | Typecheck passed; app 499/499, packaging 95/95, relay 30/30. |
| Original frozen navigation tests | 48/54 achievable; all six misses are safe NO_LOCAL_ROUTE on novel destinations. 66 guarded cases, zero wrong-target inputs and false completions. |
| Separate multilingual continuation | 36/36; 18/18 English + 18/18 Hindi/Hinglish. 33/33 boundary scenarios, no stale re-arm. 54 simulated inputs. |
| SDK37/JDK17 native linkage | All 207 pre-existing bytecode predicates passed in a new standalone build of 59 Kotlin/74 Java sources (1,113 class files), including 29 V6 and 30 V8 predicates. This is pre-R8 host compilation with the real Expo compile JAR and portable perception factory, not a signed APK or a live phone. |
| Additive V12 regression corpus on V9 | 12/12 goal and 90/90 guarded scenarios across six seeds. 42 simulated inputs, 24 simulated provider requests, zero wrong targets or false completions. Deliberately measured on the old source so that a green run on V12 cannot be reported as an improvement. |
| Device/emulator/live provider | Not run: no emulator executable, system image or KVM device in this environment. No physical device, credentials or paid usage requested. |

Original held-out runner and multilingual expectations were not modified. The older runner exercises a different production adapter from the new AgentRuntime cohort; benchmark success does not prove the full voice-to-third-party-app sequence.
