# Preparing a private test set

Keep real samples outside the repository. Use the fictional TSV in `parser/src/test/resources/fictional-messages.tsv` as a column guide. Amount and balance are integer paise. Dates use YYYY-MM-DD. Leave unknown fields empty.

Replace names, account numbers, phone numbers, payment references and other identifying details consistently. Remove OTPs entirely. Preserve wording and punctuation where possible. Label direction, type, merchant, reference, account suffix, date and balance when available.

Collect 100–200 messages across debit, credit, UPI, card, ATM, refunds, failures, autopay, promotions and OTP examples. Keep a held-out set separate from the examples used to write rules. Share only masked samples when ready.

To evaluate a private TSV locally, set `PARSER_EVALUATION_FILE` to its absolute path and run `./gradlew :parser:test --rerun-tasks`. The report is written to `parser/build/reports/parser-evaluation-private.txt` and contains counts only. Use `train` and `heldout` in the split column. Leave transaction fields blank for messages that should be ignored or reviewed.
