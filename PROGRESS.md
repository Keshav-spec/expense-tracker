# Current progress

Updated 23 December 2026

## Verified

- Initialized the Git repository and created the Android project with `app`, `data` and pure Kotlin `parser` modules.
- Android debug APK builds successfully. Parser and app JVM tests pass. The private-data evaluation test is skipped until a file is supplied.
- Room and Compose instrumentation test APKs compile successfully. Running them still requires a connected device or emulator.
- Checked the merged debug manifest. It has no internet permission and disables Android backup.
- Configured Android Studio's local Gradle JDK to Java 22. IDE sync and the debug build both succeeded.
- Fixed ICICI sender matching for `-S` and `-T` suffixes. Added aggregate import rejection counts and tests. The user confirmed history import now works.
- Added payee extraction from ICICI debit messages, UPI payment type detection, a Personal category, and automatic suggestions for food and transport merchants. The app reparses existing linked messages that were previously stored with an unknown payee. Detail view category tags can be applied to all transactions for the same payee. Debug APK builds successfully.
- Updated generic credit-message payee extraction to stop before the UPI marker and recognize incoming UPI counterparty names.
- Rebuilt the debug APK after the credit-message change.
- Updated bottom navigation so tapping Home returns to the Home destination from another tab. Rebuilt the debug APK successfully.
- Removed the real counterparty name from repository progress notes. Remaining personal-data audit must include Git history before any public sharing.
- Replaced the remaining user-derived masked account suffix and UPI-like value in parser tests with clearly fictional identifiers. Confirmed no supplied real payee/account examples remain in tracked source files.
- Spending reports now subtract same-merchant REFUND credits from debit totals and exclude refund credits from received income. Expanded transfer exclusion patterns for own-account and account-transfer messages. Parser evaluation and debug APK build succeeded.
- Fictional held-out parser evaluation: amount and direction correct in 3/3 transaction samples; field-level report at `parser/build/reports/parser-evaluation-fictional.txt`. The five-message held-out set is too small to establish production accuracy.
- Payments and equal-amount returns from the same normalized counterparty within seven days are now omitted from analysis and budget totals while remaining in transaction history. Unit tests cover a six-day match and an eight-day non-match; app unit tests and debug APK build pass.
- Replaced the README with a concise public-facing overview, feature summary, setup/build instructions, privacy limitations, and links to project docs. Added the app logo at the top.
- Public-repo audit: current worktree scan found no previously supplied real examples, and this repository has no commits to inspect for historical copies. This does not certify unrelated files or future changes; run secret scanning before the first push.
- Added SQLCipher for Android to Room with a random 32-byte database key wrapped by an AES-GCM Android Keystore key. Existing plaintext databases are exported to a temporary encrypted database and checked for raw-message count, transaction count and total amount before replacement; the preserved plaintext migration copy is removed only after SQLCipher opens the replacement. Message receivers now stage SMS into Room before scheduling a worker, and WorkManager input contains only the encrypted row ID.
- Added instrumentation tests for wrong-key open failure and plaintext migration count/total preservation. Unit tests, debug APK, and instrumentation APK compile successfully. Instrumentation tests have not run because ADB could not start in this environment.
- README privacy section now explains at-rest encryption and explicitly notes that a compromised or unlocked phone while the app is running is outside its protection.
- Fixed the launch crash found during on-device migration testing: SQLCipher `ATTACH`/`DETACH` now use `execSQL`, the export query is consumed, and the Room schema version is set after reopening the encrypted copy. The encrypted migration preservation test passes on the connected CPH2467 phone. Updated APK was installed as an in-place update and relaunched twice with the process remaining active and no AndroidRuntime crash.
- Fictional parser evaluation covers train and held-out examples. The report is in `parser/build/reports/parser-evaluation-fictional.txt`. These results do not establish real-bank accuracy.
- Spending analysis calculation tests and the updated debug APK build pass.
- Applied the attached forest, sage, mint and amber palette across the screens. Added four-item bottom navigation, redesigned summary and budget cards, and packaged the supplied adaptive app logo.
- Verified the redesigned APK builds and the JVM tests pass. See [design system](docs/design-system.md) for the palette and layout decisions. Visual check on the phone remains outstanding.

## Phase status

| Phase | Completed | Remaining |
| --- | --- | --- |
| 0. Scope and data | Version-one scope documented. ICICI identified and two example formats supplied. Private sample format and evaluation instructions prepared. | Collect 100–200 masked, labelled messages, with at least 50 initially. Identify any other banks or UPI senders. Reserve a held-out set. |
| 1. Foundation | Android modules, Compose navigation, Room schema and indexes, source links, DataStore settings, Hilt, manual entry and list, GitHub Actions, exported schema. Debug build and JVM tests pass. Instrumentation test APKs compile. | Run Room and Compose instrumentation tests on a device or emulator. |
| 2. SMS ingestion | Permission explanations, history range and background import progress, ICICI sender filter, multipart receiver, WorkManager and fingerprint deduplication. OTPs and obvious promotions rejected before enqueue. | Test real-phone delivery, restart, battery saver and permission denial. Verify import against the phone inbox. |
| 3. Parsing | ICICI debit template, fallback parser, pending/failure review, source links, reference and possible-duplicate handling, field evaluation harness. Fictional held-out evaluation reports amount/direction 3/3 on only five rows. | Expand the labelled fictional held-out corpus; current result is not a production accuracy claim. Review transfer detection and false matches. |
| 4. Categories and budgets | Category corrections and merchant rules, notes, two-category splits, monthly limits, salary-day setting, 80% and 100% in-app alerts, budget summary. Refund credits now offset same-merchant spending totals; expanded own-account transfer exclusions. | Improve matching for partial/mismatched refund merchant names; verify transfers and duplicate edge cases using labelled examples. |
| 5. Experience and security | Applied supplied visual reference and launcher icon. Added search, direction filters, home summary, bottom navigation, spending analysis with period filters, bar/line trends, category donut, payment type, merchant and budget charts. SQLCipher database encryption with Keystore-wrapped key and verified migration implemented. WorkManager receives SMS row IDs only. Added biometric/device screen-lock gate, `FLAG_SECURE`, and password-encrypted versioned Room export/restore using AES-GCM and PBKDF2. Debug APK build succeeds. | Exercise lock, picker return, encrypted export, wrong-password restore, and round-trip data on a device. Database-side totals and paging, startup profiling, and broader on-device review remain. |
| 6. Smart layer | Deferred as planned. | After personal use, evaluate optional on-device fallback and advisors with strict validation. |

## Decisions and limitations

- INR only, local storage, no login or cloud. SMS intake currently accepts ICICI senders only.
- Future autopay notices go to review until a completed payment arrives. Unknown merchants can be edited in transaction details.
- Database files are encrypted with SQLCipher. The database key is wrapped by Android Keystore and cannot be transferred to another device. Portable export files use a separate password-derived key and replace current Room data on restore.
- SMS work stores only the encrypted Room row ID in WorkManager. SMS text exists in memory while staged and processed.
- The user confirmed history import works on their phone. Background delivery, restart and battery saver still need device testing.

## Next actions

1. Supply a masked, labelled sample file using [the sample format](docs/sample-format.md). Keep personal identifiers and OTPs out of Git.
2. Run the device tests and check SMS import, new delivery, restart and battery saver on a phone.
3. Use held-out samples to measure parser accuracy before expanding bank templates.
